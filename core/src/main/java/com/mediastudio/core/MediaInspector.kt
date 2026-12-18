package com.mediastudio.core

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class InfoSection(val title: String, val rows: List<Pair<String, String>>)

/** Reads technical details of a file without changing it. */
object MediaInspector {
    suspend fun inspect(context: Context, source: SourceFile): List<InfoSection> = withContext(Dispatchers.IO) {
        val sections = ArrayList<InfoSection>()
        val file = mutableListOf("Name" to source.name, "Type" to source.mime)
        if (source.size >= 0) file.add("Size" to "${Format.bytes(source.size)} (${source.size} bytes)")
        sections.add(InfoSection("File", file))
        try {
            when {
                source.mime == "application/pdf" -> sections.add(pdf(context, source))
                source.mime.startsWith("image/") -> sections.addAll(image(context, source))
                else -> sections.addAll(media(context, source))
            }
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            throw MediaException("The details of this file could not be read. It may be damaged.", e)
        }
        sections
    }

    private fun image(context: Context, source: SourceFile): List<InfoSection> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        SourceFiles.open(context, source.uri).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0) throw MediaException("This is not a supported image, or the file is corrupted.")
        val megapixels = options.outWidth.toDouble() * options.outHeight / 1_000_000
        val picture = listOf(
            "Dimensions" to "${options.outWidth} × ${options.outHeight}",
            "Megapixels" to String.format(Locale.US, "%.1f", megapixels),
            "Format" to (options.outMimeType ?: source.mime),
        )
        val result = mutableListOf(InfoSection("Image", picture))
        val tags = listOf(
            "Camera maker" to "Make", "Camera model" to "Model", "Taken" to "DateTimeOriginal",
            "Modified" to "DateTime", "Exposure (s)" to "ExposureTime", "Aperture (f/)" to "FNumber",
            "ISO" to "ISOSpeedRatings", "Focal length" to "FocalLength", "Software" to "Software",
            "Orientation" to "Orientation",
        )
        runCatching {
            SourceFiles.open(context, source.uri).use { stream ->
                val exif = ExifInterface(stream)
                val rows = tags.mapNotNull { (label, tag) -> exif.getAttribute(tag)?.let { label to it } }.toMutableList()
                val position = FloatArray(2)
                if (exif.getLatLong(position)) {
                    rows.add("GPS location" to String.format(Locale.US, "%.5f, %.5f", position[0], position[1]))
                }
                if (rows.isNotEmpty()) result.add(InfoSection("Camera data (EXIF)", rows))
            }
        }
        return result
    }

    private fun media(context: Context, source: SourceFile): List<InfoSection> {
        val result = ArrayList<InfoSection>()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, source.uri, null)
            var durationUs = 0L
            val tracks = ArrayList<InfoSection>()
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                fun int(key: String) = if (f.containsKey(key)) runCatching { f.getInteger(key) }.getOrNull() else null
                val rows = mutableListOf("Codec" to mime)
                if (f.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = maxOf(durationUs, f.getLong(MediaFormat.KEY_DURATION))
                }
                val width = int(MediaFormat.KEY_WIDTH)
                val height = int(MediaFormat.KEY_HEIGHT)
                if (width != null && height != null) rows.add("Coded size" to "$width × $height")
                int(MediaFormat.KEY_FRAME_RATE)?.let { rows.add("Frame rate" to "$it fps") }
                int(MediaFormat.KEY_SAMPLE_RATE)?.let { rows.add("Sample rate" to "$it Hz") }
                int(MediaFormat.KEY_CHANNEL_COUNT)?.let { rows.add("Channels" to "$it") }
                int(MediaFormat.KEY_BIT_RATE)?.let { rows.add("Bitrate" to "${it / 1000} kbps") }
                int("color-transfer")?.let { if (it == 6 || it == 7) rows.add("Dynamic range" to "HDR") }
                f.getString(MediaFormat.KEY_LANGUAGE)?.let { if (it != "und") rows.add("Language" to it) }
                val kind = when {
                    mime.startsWith("video/") -> "Video track"
                    mime.startsWith("audio/") -> "Audio track"
                    else -> "Other track"
                }
                tracks.add(InfoSection(kind, rows))
            }
            if (tracks.isEmpty()) throw MediaException("No media streams were found in this file.")
            val general = ArrayList<Pair<String, String>>()
            if (durationUs > 0) {
                general.add("Duration" to Format.duration(durationUs / 1000))
                if (source.size > 0) {
                    general.add("Overall bitrate" to "${source.size * 8000 / durationUs} kbps")
                }
            }
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, source.uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.let { general.add("Rotation" to "$it°") }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                    ?.let { general.add("Date" to it) }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.let { general.add("Title" to it) }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                    ?.let { general.add("Location" to it) }
            }
            runCatching { retriever.release() }
            if (general.isNotEmpty()) result.add(InfoSection("Overview", general))
            result.addAll(tracks)
        } finally {
            extractor.release()
        }
        return result
    }

    private suspend fun pdf(context: Context, source: SourceFile): InfoSection {
        val copy = File.createTempFile("inspect", ".pdf", context.cacheDir)
        try {
            SourceFiles.copyTo(context, source.uri, copy)
            val rows = ArrayList<Pair<String, String>>()
            val descriptor = android.os.ParcelFileDescriptor.open(copy, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: SecurityException) {
                descriptor.close()
                throw MediaException("This PDF is protected with a password.", e)
            }
            renderer.use {
                rows.add("Pages" to "${it.pageCount}")
                if (it.pageCount > 0) {
                    it.openPage(0).use { page ->
                        val w = page.width * 25.4 / 72
                        val h = page.height * 25.4 / 72
                        rows.add("First page" to String.format(Locale.US, "%.0f × %.0f mm (%d × %d pt)", w, h, page.width, page.height))
                    }
                }
            }
            copy.inputStream().use { stream ->
                val head = ByteArray(8)
                if (stream.read(head) == 8) rows.add("Version" to String(head, 5, 3, Charsets.US_ASCII))
            }
            return InfoSection("Document", rows)
        } finally {
            copy.delete()
        }
    }
}
