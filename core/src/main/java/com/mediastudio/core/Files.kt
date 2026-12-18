package com.mediastudio.core

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** A user-selected document. The original is only ever opened for reading. */
data class SourceFile(val uri: Uri, val name: String, val size: Long, val mime: String)

object SourceFiles {
    suspend fun describe(context: Context, uri: Uri): SourceFile = withContext(Dispatchers.IO) {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0 && !c.isNull(n)) name = c.getString(n) ?: name
                    if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
            // Fail early if the provider will not let us read the file.
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                if (size < 0) size = it.statSize
            } ?: throw MediaException("The selected file cannot be opened.")
        } catch (e: SecurityException) {
            throw MediaException("Permission to read this file was denied. Select it again.", e)
        }
        val mime = context.contentResolver.getType(uri) ?: Format.mimeForName(name)
        SourceFile(uri, name, size, mime)
    }

    fun open(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw MediaException("The file cannot be opened.")

    /** Streams a document into a local file, honouring cancellation. */
    suspend fun copyTo(context: Context, uri: Uri, target: File) = withContext(Dispatchers.IO) {
        open(context, uri).use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(1 shl 18)
                while (true) {
                    ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
            }
        }
    }
}

/** Owns the app's temporary and output directories. */
class Workspace(context: Context) {
    private val tempRoot = File(context.cacheDir, "work")
    val outputDir = File(context.filesDir, "outputs")

    init {
        tempRoot.mkdirs()
        outputDir.mkdirs()
    }

    fun tempDir(tag: String): File = File(tempRoot, "$tag-${System.nanoTime()}").apply { mkdirs() }

    /** Removes everything left behind by cancelled or killed jobs. Call only while idle. */
    fun clearTemp() {
        tempRoot.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun tempSize(): Long = tempRoot.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Moves a finished temp file into the output folder without overwriting existing outputs. */
    @Synchronized
    fun publish(temp: File, wantedName: String): File {
        val stem = wantedName.substringBeforeLast('.')
        val ext = wantedName.substringAfterLast('.', "")
        var target = File(outputDir, wantedName)
        var i = 2
        while (target.exists()) {
            target = File(outputDir, "$stem ($i).$ext")
            i++
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target)
            temp.delete()
        }
        return target
    }

    fun requireSpace(bytes: Long) {
        val free = StatFs(outputDir.absolutePath).availableBytes
        val needed = bytes.coerceAtLeast(0) + 20L * 1024 * 1024
        if (free < needed) {
            throw MediaException(
                "Not enough storage: about ${Format.bytes(needed)} is needed, ${Format.bytes(free)} is free."
            )
        }
    }
}
