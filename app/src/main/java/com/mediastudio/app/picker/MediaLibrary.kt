package com.mediastudio.app.picker

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import com.mediastudio.core.MediaException
import com.mediastudio.core.MediaItem
import com.mediastudio.image.ImageCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class MediaKind(val label: String) { ALL("All"), PHOTOS("Photos"), VIDEOS("Videos") }

/** How much of the library the app may list. */
enum class MediaAccess { FULL, PARTIAL, NONE }

/** Reads the phone's media index. It only lists what is there; no file is copied. */
object MediaLibrary {
    private fun main(kind: MediaKind): String = when {
        Build.VERSION.SDK_INT < 33 -> Manifest.permission.READ_EXTERNAL_STORAGE
        kind == MediaKind.VIDEOS -> Manifest.permission.READ_MEDIA_VIDEO
        else -> Manifest.permission.READ_MEDIA_IMAGES
    }

    /** What to ask for: the same single request as everywhere else in the app. */
    fun permissions(kind: MediaKind): Array<String> = AppAccess.mediaPermissions()

    fun access(context: Context, kind: MediaKind): MediaAccess {
        if (kind == MediaKind.ALL) {
            val both = listOf(MediaKind.PHOTOS, MediaKind.VIDEOS).map { access(context, it) }
            return when {
                both.all { it == MediaAccess.FULL } -> MediaAccess.FULL
                both.all { it == MediaAccess.NONE } -> MediaAccess.NONE
                else -> MediaAccess.PARTIAL
            }
        }
        fun granted(name: String) =
            ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
        if (android.os.Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()) return MediaAccess.FULL
        return when {
            granted(main(kind)) -> MediaAccess.FULL
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ->
                MediaAccess.PARTIAL
            else -> MediaAccess.NONE
        }
    }

    // The last list of each kind, so that opening the picker again shows the library at once while it refreshes.
    private val memo = HashMap<MediaKind, List<MediaItem>>()

    fun cached(kind: MediaKind): List<MediaItem>? = synchronized(memo) { memo[kind] }

    suspend fun load(context: Context, kind: MediaKind): List<MediaItem> {
        val found = if (kind != MediaKind.ALL) loadOne(context, kind) else {
            // Whatever may be listed is listed; a kind that is not allowed is left out. Both are read together.
            val parts = coroutineScope {
                listOf(MediaKind.PHOTOS, MediaKind.VIDEOS)
                    .filter { mediaKind -> access(context, mediaKind) != MediaAccess.NONE }
                    .map { mediaKind -> async { loadOne(context, mediaKind) } }
                    .awaitAll()
            }
            parts.flatten().sortedByDescending { it.added }
        }
        synchronized(memo) { memo[kind] = found }
        return found
    }

    private suspend fun loadOne(context: Context, kind: MediaKind): List<MediaItem> = withContext(Dispatchers.IO) {
        val video = kind == MediaKind.VIDEOS
        val collection =
            if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = mutableListOf(
            "_id", "_display_name", "bucket_id", "bucket_display_name", "date_added", "_size",
        )
        if (video) columns.add("duration")
        val found = ArrayList<MediaItem>()
        try {
            val cursor = context.contentResolver.query(
                collection, columns.toTypedArray(), null, null, "date_added DESC",
            ) ?: throw MediaException("The media library is not available.")
            cursor.use { c ->
                while (c.moveToNext()) {
                    ensureActive()
                    val id = c.getLong(0)
                    found.add(
                        MediaItem(
                            id = id,
                            uri = ContentUris.withAppendedId(collection, id).toString(),
                            name = c.getString(1).orEmpty(),
                            folderId = c.getString(2).orEmpty(),
                            folder = c.getString(3).orEmpty(),
                            added = c.getLong(4),
                            size = c.getLong(5),
                            durationMs = if (video) c.getLong(6) else 0,
                            video = video,
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw MediaException("Access to the library was withdrawn.", e)
        } catch (e: IllegalArgumentException) {
            throw MediaException("The media library could not be read.", e)
        }
        found
    }
}

/** Small pictures for the grid, kept in memory only. */
object Thumbnails {
    private const val SIDE = 320

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount / 1024
    }

    // A few at a time: scrolling quickly must not start hundreds of decodes.
    private val gate = Semaphore(4)

    fun cached(item: MediaItem): Bitmap? = cache.get(key(item))

    private fun key(item: MediaItem) = "${item.uri}:${item.size}"

    suspend fun load(context: Context, item: MediaItem): Bitmap? {
        cached(item)?.let { return it }
        return gate.withPermit {
            cached(item) ?: try {
                read(context, item)?.also { cache.put(key(item), it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A damaged file shows a placeholder.
                null
            }
        }
    }

    private suspend fun read(context: Context, item: MediaItem): Bitmap? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(item.uri)
        if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.loadThumbnail(uri, Size(SIDE, SIDE), null)
        } else if (item.video) {
            @Suppress("DEPRECATION")
            MediaStore.Video.Thumbnails.getThumbnail(
                context.contentResolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null,
            )
        } else {
            // Decoding it ourselves keeps the orientation right on old versions.
            ImageCodec.decode(context, uri, SIDE * SIDE * 2).bitmap
        }
    }
}
