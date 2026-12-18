package com.mediastudio.pdf

import android.content.Context
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Joins documents page by page without rasterising them, so text stays selectable and pictures
 * keep their original quality. Memory use is bounded by buffering to temporary files.
 */
class PdfMerge(private val context: Context) {
    suspend fun merge(job: JobContext, sources: List<SourceFile>, name: String? = null): Unit = withContext(Dispatchers.IO) {
        if (sources.size < 2) throw MediaException("Add at least two PDF files to merge.")
        PDFBoxResourceLoader.init(context.applicationContext)
        fun memory() = MemoryUsageSetting.setupMixed(8L * 1024 * 1024).setTempDir(job.tempDir)

        val open = ArrayList<PDDocument>()
        var target: PDDocument? = null
        try {
            val output = PDDocument(memory())
            target = output
            val merger = PDFMergerUtility()
            sources.forEachIndexed { index, source ->
                ensureActive()
                job.progress.stage("Adding ${source.name}")
                job.progress.update(index.toFloat() / (sources.size + 1))
                val copy = File(job.tempDir, "input-$index.pdf")
                SourceFiles.copyTo(context, source.uri, copy)
                val document = try {
                    PDDocument.load(copy, memory())
                } catch (e: InvalidPasswordException) {
                    throw MediaException("${source.name} is protected with a password and cannot be merged.", e)
                } catch (e: IOException) {
                    throw MediaException("${source.name} is damaged or is not a PDF.", e)
                }
                // Sources must stay open until the result has been saved.
                open.add(document)
                if (document.isEncrypted) document.setAllSecurityToBeRemoved(true)
                merger.appendDocument(output, document)
            }
            ensureActive()
            job.progress.stage("Writing PDF")
            val file = job.newOutput("${name ?: (Format.baseName(sources[0].name) + "-merged")}.pdf")
            output.save(file)
            job.note("${output.numberOfPages} pages from ${sources.size} files.")
        } finally {
            runCatching { target?.close() }
            open.forEach { runCatching { it.close() } }
        }
    }
}
