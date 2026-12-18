package com.mediastudio.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.min

/** Turns the page list of the PDF workspace into files. */
class PdfStudio(
    private val context: Context,
    private val device: DeviceProfile,
    private val pictureWriter: ImagesToPdf,
    private val merger: PdfMerge,
) {
    private fun file(source: PdfSource) = SourceFile(
        Uri.parse(source.uri), source.name, 0, if (source.isPdf) "application/pdf" else "image/*",
    )

    private fun memory(job: JobContext) =
        MemoryUsageSetting.setupMixed(8L * 1024 * 1024).setTempDir(job.tempDir)

    private fun load(job: JobContext, copy: File, name: String): PDDocument = try {
        val document = PDDocument.load(copy, memory(job))
        if (document.isEncrypted) document.setAllSecurityToBeRemoved(true)
        document
    } catch (e: InvalidPasswordException) {
        throw MediaException("$name is protected with a password and cannot be used.", e)
    } catch (e: IOException) {
        throw MediaException("$name is damaged or is not a PDF.", e)
    }

    /**
     * Saves [items] as one PDF. PDF pages are copied as they are, so their text stays selectable.
     * [options] sets the paper for pages made from pictures.
     */
    suspend fun export(
        job: JobContext, project: PdfProject, items: List<PdfPageItem>, options: PdfOptions, name: String,
    ): Unit = withContext(Dispatchers.IO) {
        if (items.isEmpty()) throw MediaException("There are no pages to save.")
        if (PdfProject.isPlainMerge(project, items)) {
            val documents = items.filter { it.page == 0 }.map { file(project.source(it)) }
            merger.merge(job, documents, name)
            return@withContext
        }
        val pictures = items.filter { !project.source(it).isPdf }
        if (pictures.size == items.size && items.all { it.turns == 0 }) {
            val output = job.newOutput("$name.pdf")
            val kept = pictureWriter.write(job, items.map { file(project.source(it)) }, options, output)
            if (kept > 0) job.note("$kept JPEG page(s) embedded without re-encoding.")
            job.note("${items.size} page(s), ${Format.bytes(output.length())}.")
            return@withContext
        }

        PDFBoxResourceLoader.init(context.applicationContext)
        val open = ArrayList<PDDocument>()
        val documents = HashMap<Int, PDDocument>()
        try {
            var pictureDocument: PDDocument? = null
            if (pictures.isNotEmpty()) {
                val pages = File(job.tempDir, "pictures.pdf")
                pictureWriter.write(job, pictures.map { file(project.source(it)) }, options, pages)
                pictureDocument = load(job, pages, "The picture pages").also { open.add(it) }
            }
            val output = PDDocument(memory(job))
            open.add(output)
            var nextPicture = 0
            var removedLinks = false
            var forms = false
            items.forEachIndexed { index, item ->
                ensureActive()
                job.progress.stage("Page ${index + 1} of ${items.size}")
                job.progress.update(index.toFloat() / (items.size + 1))
                val source = project.source(item)
                val page: PDPage = if (source.isPdf) {
                    val document = documents.getOrPut(item.source) {
                        val copy = File(job.tempDir, "input-${item.source}.pdf")
                        SourceFiles.copyTo(context, Uri.parse(source.uri), copy)
                        // Sources stay open until the result has been saved.
                        load(job, copy, source.name).also { open.add(it) }
                    }
                    if (item.page >= document.numberOfPages) {
                        throw MediaException("${source.name} has changed since it was added.")
                    }
                    document.getPage(item.page)
                } else {
                    pictureDocument!!.getPage(nextPicture++)
                }
                val copy = output.importPage(page)
                // Resources and rotation may be inherited from the old document's page tree.
                copy.resources = page.resources
                copy.rotation = Math.floorMod(page.rotation + item.turns * 90, 360)
                // References to other pages would pull the whole source document into the result.
                copy.cosObject.removeItem(COSName.getPDFName("B"))
                val annotations = page.annotations
                val kept = annotations.filter {
                    !(it is PDAnnotationLink && (it.destination != null || it.action is PDActionGoTo))
                }
                if (kept.size < annotations.size) removedLinks = true
                kept.forEach {
                    it.cosObject.removeItem(COSName.P)
                    if (it is PDAnnotationWidget) {
                        it.cosObject.removeItem(COSName.PARENT)
                        forms = true
                    }
                }
                copy.annotations = kept
            }
            ensureActive()
            job.progress.stage("Writing PDF")
            val file = job.newOutput("$name.pdf")
            output.save(file)
            if (removedLinks) job.note("Links between pages were removed. Web links are kept.")
            if (forms) job.note("Form fields are shown but can no longer be filled in.")
            job.note("${items.size} page(s), ${Format.bytes(file.length())}.")
        } finally {
            open.forEach { runCatching { it.close() } }
        }
    }

    private fun encode(bitmap: Bitmap, file: File, format: PageFormat, quality: Int) {
        @Suppress("DEPRECATION")
        val compress = when (format) {
            PageFormat.PNG -> Bitmap.CompressFormat.PNG
            PageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            PageFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else Bitmap.CompressFormat.WEBP
        }
        file.outputStream().buffered().use {
            if (!bitmap.compress(compress, quality, it)) throw MediaException("A page could not be encoded.")
        }
    }

    /** Decodes a picture the right way up, with transparency placed on white where JPEG needs it. */
    private fun picture(uri: Uri, maxPixels: Int, turns: Int): Pair<Bitmap, Boolean> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        SourceFiles.open(context, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw MediaException("Unsupported or corrupted image.")
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > maxPixels) sample *= 2
        val decode = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = SourceFiles.open(context, uri).use { BitmapFactory.decodeStream(it, null, decode) }
            ?: throw MediaException("The image could not be decoded.")
        // The HEIF decoder already applies the stored orientation.
        val orientation = if (bounds.outMimeType.orEmpty().contains("hei")) 1 else try {
            SourceFiles.open(context, uri).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        } catch (_: IOException) {
            1
        }
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.postScale(-1f, 1f)
            3 -> matrix.postRotate(180f)
            4 -> matrix.postScale(1f, -1f)
            5 -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            6 -> matrix.postRotate(90f)
            7 -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            8 -> matrix.postRotate(270f)
        }
        matrix.postRotate(turns * 90f)
        if (!matrix.isIdentity) {
            val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (turned !== bitmap) bitmap.recycle()
            bitmap = turned
        }
        return bitmap to (sample > 1)
    }

    private fun turn(bitmap: Bitmap, turns: Int): Bitmap {
        if (turns == 0) return bitmap
        val matrix = Matrix().apply { postRotate(turns * 90f) }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** Saves each of [items] as a picture. */
    suspend fun pictures(
        job: JobContext, project: PdfProject, items: List<PdfPageItem>, dpi: Int, format: PageFormat,
        quality: Int, name: String,
    ): Unit = withContext(Dispatchers.IO) {
        if (items.isEmpty()) throw MediaException("There are no pages to save.")
        val readers = HashMap<Int, PdfDocumentReader>()
        val maxPixels = min(device.maxImagePixels(), 36_000_000)
        val digits = project.pages.size.toString().length
        var limitedPages = 0
        try {
            items.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                job.progress.stage("Page ${index + 1} of ${items.size}")
                job.progress.update(index.toFloat() / items.size)
                val source = project.source(item)
                val (bitmap, limited) = if (source.isPdf) {
                    val reader = readers[item.source] ?: PdfDocumentReader.open(
                        context, Uri.parse(source.uri), File(job.tempDir, "source-${item.source}").apply { mkdirs() },
                    ).also { readers[item.source] = it }
                    val (page, small) = reader.render(item.page, dpi / 72f, maxPixels)
                    turn(page, item.turns) to small
                } else {
                    picture(Uri.parse(source.uri), maxPixels, item.turns)
                }
                if (limited) limitedPages++
                try {
                    // Numbered by the page's place in the document.
                    val number = (project.pages.indexOf(item) + 1).toString().padStart(digits, '0')
                    val image = if (format == PageFormat.JPEG && bitmap.hasAlpha()) onWhite(bitmap) else bitmap
                    try {
                        encode(image, job.newOutput("$name-p$number.${format.extension}"), format, quality)
                    } finally {
                        if (image !== bitmap) image.recycle()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            if (limitedPages > 0) job.note("$limitedPages very large page(s) were saved smaller to fit memory.")
        } finally {
            withContext(NonCancellable) { readers.values.forEach { it.close() } }
        }
    }

    private fun onWhite(bitmap: Bitmap): Bitmap {
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(flat).apply {
            drawColor(android.graphics.Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        return flat
    }

    /** Saves the pictures stored inside the PDF pages among [items], at their own resolution. */
    suspend fun embedded(
        job: JobContext, project: PdfProject, items: List<PdfPageItem>, name: String,
    ): Unit = withContext(Dispatchers.IO) {
        val pages = items.filter { project.source(it).isPdf }.distinctBy { it.source to it.page }
        if (pages.isEmpty()) throw MediaException("Choose at least one page that came from a PDF.")
        PDFBoxResourceLoader.init(context.applicationContext)
        val maxPixels = device.maxImagePixels().toLong()
        val documents = HashMap<Int, PDDocument>()
        // A picture used on several pages is saved once.
        val seen = IdentityHashMap<Any, Boolean>()
        var saved = 0
        var failed = 0
        var tiny = 0

        fun save(image: PDImageXObject, label: String) {
            if (image.width < SMALLEST || image.height < SMALLEST) {
                tiny++
                return
            }
            if (saved >= MOST) return
            try {
                val filters = image.stream.filters?.map { it.name }.orEmpty()
                val masked = image.cosObject.containsKey(COSName.SMASK) || image.cosObject.containsKey(COSName.MASK)
                val raw = EmbeddedImages.rawExtension(filters, masked)
                if (raw != null) {
                    val file = job.newOutput("$label-${saved + 1}.$raw")
                    image.cosObject.createRawInputStream().use { input ->
                        file.outputStream().use { input.copyTo(it, 1 shl 16) }
                    }
                } else {
                    if (image.width.toLong() * image.height > maxPixels) {
                        failed++
                        return
                    }
                    // The library may keep this bitmap, so it is left to the garbage collector.
                    encode(image.image, job.newOutput("$label-${saved + 1}.png"), PageFormat.PNG, 100)
                }
                saved++
            } catch (_: IOException) {
                failed++
            } catch (_: RuntimeException) {
                failed++
            } catch (_: OutOfMemoryError) {
                failed++
            } catch (_: LinkageError) {
                // Some formats, such as JPEG 2000, need a decoder which is not included.
                failed++
            }
        }

        fun walk(resources: PDResources?, label: String, depth: Int) {
            if (resources == null || depth > 8) return
            for (key in resources.xObjectNames) {
                ensureActive()
                val found = try {
                    resources.getXObject(key)
                } catch (_: IOException) {
                    failed++
                    continue
                }
                if (found is PDImageXObject) {
                    if (seen.put(found.cosObject, true) == null) save(found, label)
                } else if (found is PDFormXObject) {
                    if (seen.put(found.cosObject, true) == null) walk(found.resources, label, depth + 1)
                }
            }
        }

        try {
            pages.forEachIndexed { index, item ->
                ensureActive()
                job.progress.stage("Searching page ${index + 1} of ${pages.size}")
                job.progress.update(index.toFloat() / pages.size)
                val source = project.source(item)
                val document = documents.getOrPut(item.source) {
                    val copy = File(job.tempDir, "input-${item.source}.pdf")
                    SourceFiles.copyTo(context, Uri.parse(source.uri), copy)
                    load(job, copy, source.name)
                }
                if (item.page < document.numberOfPages) {
                    walk(document.getPage(item.page).resources, "$name-p${item.page + 1}", 0)
                }
            }
            if (saved == 0) {
                throw MediaException(
                    "No pictures that can be extracted are stored in these pages. Save the pages as pictures instead.",
                )
            }
            job.note("$saved picture(s) extracted.")
            if (failed > 0) job.note("$failed picture(s) use a format that could not be read.")
            if (tiny > 0) job.note("$tiny very small decoration(s) were skipped.")
            if (saved >= MOST) job.note("Stopped after $MOST pictures.")
        } finally {
            documents.values.forEach { runCatching { it.close() } }
        }
    }

    private companion object {
        const val SMALLEST = 8
        const val MOST = 1000
    }
}
