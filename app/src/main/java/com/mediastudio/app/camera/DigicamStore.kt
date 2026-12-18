package com.mediastudio.app.camera

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediastudio.core.DigicamNames
import com.mediastudio.core.MediaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** One photo of the Digicam gallery. [file] is set for photos kept inside the app. */
class DigicamPhoto(val uri: Uri, val name: String, val taken: Long, val file: File?, val video: Boolean = false) {
    val internal get() = file != null

    /** The camera that made it: the last part of the name, as it is saved. */
    val camera: String? get() = name.substringAfterLast('_', "").takeIf { id -> com.mediastudio.image.camera.Cameras.all.any { it.id == id } }
}

/** A picture that has been taken and is still being developed at full size. */
class PendingShot(val id: Long, val preview: Bitmap) {
    /** Set once the finished file exists. */
    var uri by mutableStateOf<Uri?>(null)
}

/**
 * Where Digicam photos go. Photos can be kept inside the app (private, not shown by other apps)
 * or added to the phone's gallery; this class lists both so that the Digicam gallery shows every
 * photo the camera has taken.
 */
object DigicamStore {
    /** Shots shown in the gallery from the moment of exposure, newest first. */
    val pending = mutableStateListOf<PendingShot>()

    /** Goes up whenever a developed shot reaches storage, so an open gallery reads the list again. */
    var revision by mutableIntStateOf(0)

    private fun folder(context: Context) = File(context.filesDir, "digicam").apply { mkdirs() }

    /** Writes a JPEG inside the app. The file only appears once it is complete. */
    suspend fun save(context: Context, bitmap: Bitmap, name: String, quality: Int = 95): Uri =
        withContext(Dispatchers.IO) {
            val dir = folder(context)
            var file = File(dir, "$name.jpg")
            var i = 2
            while (file.exists()) file = File(dir, "$name ($i).jpg").also { i++ }
            val partial = File(dir, "${file.name}.part")
            try {
                partial.outputStream().use {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw MediaException("The photo could not be encoded.")
                }
                if (!partial.renameTo(file)) throw MediaException("The photo could not be saved.")
            } catch (e: IOException) {
                throw MediaException("The photo could not be saved. Check the free storage.", e)
            } finally {
                partial.delete()
            }
            Uri.fromFile(file)
        }

    /** Keeps a recorded clip inside the app; the recording file is moved, not copied. */
    suspend fun saveVideo(context: Context, source: File, name: String): Uri = withContext(Dispatchers.IO) {
        val dir = folder(context)
        var file = File(dir, "$name.mp4")
        var i = 2
        while (file.exists()) file = File(dir, "$name ($i).mp4").also { i++ }
        if (!source.renameTo(file)) {
            try {
                source.copyTo(file)
                source.delete()
            } catch (e: IOException) {
                throw MediaException("The video could not be saved. Check the free storage.", e)
            }
        }
        Uri.fromFile(file)
    }

    /** Every photo and video, newest first. */
    suspend fun list(context: Context): List<DigicamPhoto> = withContext(Dispatchers.IO) {
        val own = folder(context).listFiles { f -> f.isFile && (f.name.endsWith(".jpg") || f.name.endsWith(".mp4")) }.orEmpty()
            .map { DigicamPhoto(Uri.fromFile(it), it.nameWithoutExtension, it.lastModified(), it, it.name.endsWith(".mp4")) }
        // A photo also copied to the phone's gallery is listed once, from the app's own copy.
        val kept = own.map { it.name }.toSet()
        val linked = own.flatMap { links(context, it.file!!) }.toSet()
        own + gallery(context).filter { it.name !in kept && it.uri.toString() !in linked }
    }.sortedByDescending { it.taken }

    /** Photos this app added to the phone's gallery; the app may always read what it created. */
    private fun gallery(context: Context): List<DigicamPhoto> {
        val found = ArrayList<DigicamPhoto>()
        try {
            val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val columns = arrayOf("_id", "_display_name", "date_added")
            val selection = if (Build.VERSION.SDK_INT >= 29) "relative_path LIKE ?" else "_data LIKE ?"
            val argument = if (Build.VERSION.SDK_INT >= 29) "%/${Gallery.FOLDER}/" else "%/${Gallery.FOLDER}/%"
            context.contentResolver.query(collection, columns, selection, arrayOf(argument), "date_added DESC")?.use { c ->
                while (c.moveToNext()) {
                    // Other Pixonical exports may share the folder; they are not camera shots.
                    if (!DigicamNames.isShot(c.getString(1).orEmpty().substringBeforeLast('.'))) continue
                    val id = c.getLong(0)
                    found.add(
                        DigicamPhoto(
                            ContentUris.withAppendedId(collection, id),
                            c.getString(1).orEmpty().substringBeforeLast('.'), c.getLong(2) * 1000, null,
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // No access to the phone's gallery: the photos kept inside the app are still listed.
        } catch (_: IllegalArgumentException) {
        }
        return found
    }

    private fun copies(context: Context) = context.getSharedPreferences("digicam_copies", Context.MODE_PRIVATE)

    private fun links(context: Context, file: File): Set<String> =
        copies(context).getStringSet(file.name, null).orEmpty()

    /** Remembers that [copy] in the phone's gallery belongs to the app's [own] file, so both are deleted together. */
    fun link(context: Context, own: File, copy: Uri) {
        if (copy == Uri.EMPTY) return
        copies(context).edit().putStringSet(own.name, HashSet(links(context, own) + copy.toString())).apply()
    }

    /** Copies an app photo to the phone's gallery; the original stays in the app. */
    suspend fun exportToDevice(context: Context, photo: DigicamPhoto): Uri {
        val file = photo.file ?: throw MediaException("This is already in the phone's gallery.")
        val copy = if (photo.video) Gallery.copyVideo(context, file, photo.name) else Gallery.copyJpeg(context, file, photo.name)
        link(context, file, copy)
        return copy
    }

    /** Copies in the phone's gallery carrying exactly this name, for shots saved before copies were remembered. */
    private fun named(context: Context, name: String, video: Boolean): List<Uri> {
        val found = ArrayList<Uri>()
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val file = if (video) "$name.mp4" else "$name.jpg"
        val folder = if (Build.VERSION.SDK_INT >= 29) "relative_path LIKE ?" else "_data LIKE ?"
        val path = if (Build.VERSION.SDK_INT >= 29) "%/${Gallery.FOLDER}/" else "%/${Gallery.FOLDER}/%"
        try {
            context.contentResolver.query(collection, arrayOf("_id"), "_display_name = ? AND $folder", arrayOf(file, path), null)?.use { c ->
                while (c.moveToNext()) found.add(ContentUris.withAppendedId(collection, c.getLong(0)))
            }
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        }
        return found
    }

    /** The row id is what identifies an item; the same item can be addressed through two volume names. */
    private fun key(uri: Uri) = if (uri.scheme == "content") "${uri.pathSegments.getOrNull(1)}/${uri.lastPathSegment}" else uri.toString()

    /** Whether the phone's gallery already holds a copy of this app photo. */
    suspend fun isOnDevice(context: Context, photo: DigicamPhoto): Boolean = withContext(Dispatchers.IO) {
        photo.file == null || named(context, photo.name, photo.video).isNotEmpty()
    }

    /**
     * Deletes shots everywhere: the app's files and every copy in the phone's gallery. Returns null when
     * done. When Android wants the person to confirm (files this installation does not own), returns one
     * request to show; call [delete] again with the same list after they agree.
     */
    suspend fun delete(context: Context, photos: List<DigicamPhoto>): IntentSender? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val refused = ArrayList<Uri>()
        val done = ArrayList<DigicamPhoto>()
        for (photo in photos) {
            val own = photo.file
            val targets = if (own == null) listOf(photo.uri)
            else (links(context, own).map(Uri::parse) + named(context, photo.name, photo.video)).distinctBy(::key)
            var blocked = false
            for (uri in targets) {
                if (uri.scheme == "file") {
                    val file = File(uri.path.orEmpty())
                    if (file.exists() && !file.delete()) throw MediaException("The copy in the phone's gallery could not be deleted.")
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    continue
                }
                try {
                    resolver.delete(uri, null, null)
                } catch (e: SecurityException) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        refused.add(uri)
                        blocked = true
                    } else if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException) {
                        done.forEach { forget(context, it) }
                        return@withContext e.userAction.actionIntent.intentSender
                    } else throw MediaException("Android did not allow the copy in the phone's gallery to be deleted.", e)
                }
            }
            if (!blocked) done.add(photo)
        }
        done.forEach { forget(context, it) }
        if (Build.VERSION.SDK_INT >= 30 && refused.isNotEmpty()) {
            return@withContext MediaStore.createDeleteRequest(resolver, refused).intentSender
        }
        null
    }

    private fun forget(context: Context, photo: DigicamPhoto) {
        val own = photo.file ?: return
        if (own.exists() && !own.delete()) throw MediaException("The photo could not be deleted.")
        copies(context).edit().remove(own.name).apply()
    }
}
