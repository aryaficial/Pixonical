package com.mediastudio.app.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.mediastudio.core.MediaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/** Adds finished photos to Pictures/Pixonical, where the phone's gallery shows them. */
object Gallery {
    const val FOLDER = "Pixonical"

    /** Before Android 10 writing to shared storage needs a permission. */
    val needsPermission: Boolean get() = Build.VERSION.SDK_INT < 29

    suspend fun saveJpeg(context: Context, bitmap: Bitmap, name: String, quality: Int = 95): Uri =
        write(context, name) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw MediaException("The photo could not be encoded.")
        }

    /** Copies a finished JPEG, such as one kept inside the app, to the gallery without re-encoding it. */
    suspend fun copyJpeg(context: Context, file: File, name: String): Uri =
        write(context, name) { out -> file.inputStream().use { it.copyTo(out) } }

    /** Copies a finished clip to Movies/Pixonical. */
    suspend fun copyVideo(context: Context, file: File, name: String): Uri = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw MediaException("The gallery did not accept the video.")
            var finished = false
            try {
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw MediaException("The video could not be written.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                finished = true
            } catch (e: IOException) {
                throw MediaException("The video could not be saved. Check the free storage.", e)
            } finally {
                if (!finished) resolver.delete(uri, null, null)
            }
            uri
        } else {
            @Suppress("DEPRECATION")
            val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val folder = File(movies, FOLDER)
            if (!folder.isDirectory && !folder.mkdirs()) throw MediaException("The Movies folder cannot be written.")
            val target = File(folder, "$name.mp4")
            try {
                file.copyTo(target, overwrite = true)
            } catch (e: IOException) {
                throw MediaException("The video could not be saved. Check the free storage.", e)
            }
            Uri.fromFile(target)
        }
    }

    private suspend fun write(context: Context, name: String, writer: (java.io.OutputStream) -> Unit): Uri =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 29) modern(context, name, writer) else legacy(context, name, writer)
        }

    @androidx.annotation.RequiresApi(29)
    private fun modern(context: Context, name: String, writer: (java.io.OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw MediaException("The gallery did not accept the photo.")
        var finished = false
        try {
            resolver.openOutputStream(uri)?.use(writer) ?: throw MediaException("The photo could not be written.")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            finished = true
        } catch (e: IOException) {
            throw MediaException("The photo could not be saved. Check the free storage.", e)
        } finally {
            if (!finished) resolver.delete(uri, null, null)
        }
        return uri
    }

    private suspend fun legacy(context: Context, name: String, writer: (java.io.OutputStream) -> Unit): Uri {
        @Suppress("DEPRECATION")
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val folder = File(pictures, FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw MediaException("The Pictures folder cannot be written.")
        var file = File(folder, "$name.jpg")
        var i = 2
        while (file.exists()) file = File(folder, "$name ($i).jpg").also { i++ }
        try {
            file.outputStream().use(writer)
        } catch (e: IOException) {
            file.delete()
            throw MediaException("The photo could not be saved. Check the free storage.", e)
        }
        return suspendCancellableCoroutine { result ->
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg")) { _, uri ->
                if (result.isActive) result.resume(uri ?: Uri.EMPTY)
            }
        }
    }
}
