package com.mediastudio.app.studio.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.mediastudio.audio.MixLibrary
import com.mediastudio.image.ImageCodec
import com.mediastudio.video.timeline.MediaRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * The small pictures and loudness outlines drawn on the timeline. They are made in the background,
 * newest request first, and [version] changes whenever another one is ready.
 */
class TimelineArt(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: MixLibrary,
) {
    var version by mutableIntStateOf(0)
        private set

    private data class Key(val uri: String, val timeUs: Long)

    private val pictures = object : LinkedHashMap<Key, Bitmap?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Bitmap?>?) = size > CACHE
    }
    private val waiting = ArrayDeque<Pair<MediaRef, Long>>()
    private val asked = HashSet<Key>()
    private var worker: Job? = null

    private val outlines = HashMap<String, FloatArray>()
    private val outlinesAsked = HashSet<String>()
    private val complete = HashSet<String>()

    // Used by the worker only.
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverUri: String? = null

    /** The frame of [media] near [timeUs], or null while it is being made. */
    fun picture(media: MediaRef, timeUs: Long): Bitmap? {
        val key = Key(media.uri, if (media.isVideo) timeUs else 0)
        if (pictures.containsKey(key)) return pictures[key]
        if (asked.add(key)) {
            waiting.addFirst(media to key.timeUs)
            // Requests for pictures that have scrolled far away are forgotten.
            while (waiting.size > WAITING) {
                val (old, time) = waiting.removeLast()
                asked.remove(Key(old.uri, time))
            }
            work()
        }
        return null
    }

    private fun work() {
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (true) {
                val (media, time) = waiting.removeFirstOrNull() ?: break
                val bitmap = withContext(Dispatchers.IO) { load(media, time) }
                val key = Key(media.uri, time)
                pictures[key] = bitmap
                asked.remove(key)
                version++
            }
        }
    }

    private suspend fun load(media: MediaRef, timeUs: Long): Bitmap? = try {
        val full = if (media.isVideo) {
            if (retrieverUri != media.uri) {
                retriever?.release()
                retriever = null
                retrieverUri = null
                val next = MediaMetadataRetriever()
                next.setDataSource(context, Uri.parse(media.uri))
                retriever = next
                retrieverUri = media.uri
            }
            // Where the system allows, the frame is scaled while it is read, not afterwards.
            if (Build.VERSION.SDK_INT >= 27) {
                retriever?.getScaledFrameAtTime(
                    timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, HEIGHT * 2, HEIGHT * 2)
            } else {
                retriever?.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        } else ImageCodec.decode(context, Uri.parse(media.uri), 40_000).bitmap
        full?.let {
            val k = min(1f, HEIGHT.toFloat() / max(1, min(it.width, it.height)))
            if (k >= 1f) it
            else Bitmap.createScaledBitmap(it, max(1, (it.width * k).toInt()), max(1, (it.height * k).toInt()), true)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // A missing picture leaves a plain block on the timeline.
        null
    }

    /**
     * Peak levels over the whole length of a sound file, or null before any are known. While a file
     * is being measured for the first time, the part not read yet is flat.
     */
    fun outline(uri: String, durationUs: Long): FloatArray? {
        if (outlinesAsked.add(uri)) {
            scope.launch {
                val result = try {
                    val buckets = (durationUs / 50_000).toInt().coerceIn(100, 8000)
                    library.outline(uri, durationUs, buckets) { part ->
                        outlines[uri] = part
                        version++
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    FloatArray(0)
                }
                outlines[uri] = result
                complete.add(uri)
                version++
            }
        }
        return outlines[uri]
    }

    /** The outline of [uri] once the whole file has been measured. */
    fun measured(uri: String): FloatArray? = outlines[uri]?.takeIf { uri in complete }

    fun close() {
        worker?.cancel()
        waiting.clear()
        retriever?.let { old -> runCatching { old.release() } }
        retriever = null
        retrieverUri = null
    }

    private companion object {
        const val CACHE = 240
        const val WAITING = 60
        const val HEIGHT = 96
    }
}
