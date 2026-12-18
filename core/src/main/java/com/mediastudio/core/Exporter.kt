package com.mediastudio.core

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Copies finished outputs to the person's Downloads folder, or to the folder they chose in Settings. */
object Exporter {
    suspend fun saveTo(context: Context, source: File, target: Uri) = withContext(Dispatchers.IO) {
        if (!source.isFile) throw MediaException("The output no longer exists.")
        context.contentResolver.openOutputStream(target, "w")?.use { out ->
            source.inputStream().use { it.copyTo(out, 1 shl 18) }
        } ?: throw MediaException("The chosen location cannot be written.")
    }

    /** Folder inside Downloads that automatic saves go to. */
    const val DOWNLOADS_SUB = "Pixonical"

    /** A name that does not exist yet in [taken], adding " (2)", " (3)" before the extension. */
    fun uniqueName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val stem = name.substring(0, dot)
        val ext = name.substring(dot)
        var n = 2
        while ("$stem ($n)$ext" in taken) n++
        return "$stem ($n)$ext"
    }

    /** Saves one file to Downloads/Pixonical. On Android 10+ through MediaStore, before that straight to the folder. */
    suspend fun saveToDownloads(context: Context, source: File, displayName: String = source.name): String = withContext(Dispatchers.IO) {
        if (!source.isFile) throw MediaException("The output no longer exists.")
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, Format.mimeForName(displayName))
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOADS_SUB")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw MediaException("Could not create a file in Downloads.")
            try {
                resolver.openOutputStream(uri, "w")?.use { out -> source.inputStream().use { it.copyTo(out, 1 shl 18) } }
                    ?: throw MediaException("Downloads cannot be written.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DOWNLOADS_SUB)
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw MediaException("Downloads cannot be written. Choose another folder in Settings, Media and storage.")
            }
            val target = File(dir, uniqueName(displayName, dir.list()?.toSet().orEmpty()))
            try {
                source.copyTo(target, overwrite = false)
            } catch (e: java.io.IOException) {
                throw MediaException("Downloads cannot be written. Choose another folder in Settings, Media and storage.")
            }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), null, null)
        }
        "Downloads/$DOWNLOADS_SUB"
    }

    /**
     * Saves files without asking: into the folder chosen in Settings when there is one, otherwise Downloads.
     * Returns where they went, in words for a toast.
     */
    suspend fun saveAuto(context: Context, sources: List<File>, chosenTree: String?): String {
        val files = sources.filter { it.isFile }
        if (files.isEmpty()) throw MediaException("The output no longer exists.")
        if (chosenTree != null) {
            saveToFolder(context, files, Uri.parse(chosenTree))
            return "your chosen folder"
        }
        var where = "Downloads"
        files.forEach { where = saveToDownloads(context, it) }
        return where
    }

    /** Bundles files into one archive in the save location. */
    suspend fun saveZipAuto(context: Context, sources: List<File>, name: String, chosenTree: String?): String {
        val zip = File(context.cacheDir, name)
        try {
            val tmp = withContext(Dispatchers.IO) { zip.delete(); zip.createNewFile(); zip }
            zipToFile(sources, tmp)
            return saveAuto(context, listOf(tmp), chosenTree)
        } finally {
            zip.delete()
        }
    }

    private suspend fun zipToFile(sources: List<File>, target: File) = withContext(Dispatchers.IO) {
        target.outputStream().use { out ->
            ZipOutputStream(out.buffered()).use { zip -> writeEntries(zip, sources) }
        }
    }

    private fun writeEntries(zip: ZipOutputStream, sources: List<File>) {
        sources.filter { it.isFile }.forEach { file ->
            val crc = CRC32()
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    crc.update(buffer, 0, n)
                }
            }
            val entry = ZipEntry(file.name)
            entry.method = ZipEntry.STORED
            entry.size = file.length()
            entry.compressedSize = file.length()
            entry.crc = crc.value
            zip.putNextEntry(entry)
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    suspend fun saveToFolder(context: Context, sources: List<File>, tree: Uri) = withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        sources.forEach { file ->
            val doc = DocumentsContract.createDocument(
                context.contentResolver, parent, Format.mimeForName(file.name), file.name
            ) ?: throw MediaException("Could not create a file in the chosen folder.")
            saveTo(context, file, doc)
        }
    }

    /** Bundles many pages into one archive. Images are already compressed, so entries are stored. */
    suspend fun zipTo(context: Context, sources: List<File>, target: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(target, "w")?.use { out ->
            ZipOutputStream(out.buffered()).use { zip ->
                sources.filter { it.isFile }.forEach { file ->
                    val crc = CRC32()
                    file.inputStream().use { input ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            crc.update(buffer, 0, n)
                        }
                    }
                    val entry = ZipEntry(file.name)
                    entry.method = ZipEntry.STORED
                    entry.size = file.length()
                    entry.compressedSize = file.length()
                    entry.crc = crc.value
                    zip.putNextEntry(entry)
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } ?: throw MediaException("The chosen location cannot be written.")
    }
}
