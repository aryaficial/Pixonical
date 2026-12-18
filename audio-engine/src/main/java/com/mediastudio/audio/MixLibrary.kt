package com.mediastudio.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mediastudio.core.MediaException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Prepared sound for one version of a timeline. Close it when a newer one replaces it. */
class SoundMix(val mixer: Mixer, private val sources: List<PcmSource>) : Closeable {
    /** A reading error met after a mix made for immediate playback had started. */
    val failure: Throwable? get() = sources.firstNotNullOfOrNull { (it as? GrowingPcmSource)?.failure }

    override fun close() = sources.forEach { it.close() }
}

/** The file types a mix can be saved as. */
val MIX_OUTPUTS = listOf(AudioOutput.M4A, AudioOutput.WAV, AudioOutput.FLAC)

val AudioOutput.mixExtension: String
    get() = when (this) {
        AudioOutput.WAV -> "wav"
        AudioOutput.FLAC -> "flac"
        else -> "m4a"
    }

/** An encoder for the mixer's stereo output. */
fun mixSink(file: File, format: AudioOutput): PcmSink = when (format) {
    AudioOutput.WAV -> WavWriter(file, Mixer.RATE, 2)
    AudioOutput.FLAC -> FlacSink(file, Mixer.RATE, 2)
    else -> AacSink(file, Mixer.RATE, 2)
}

/**
 * Decodes each sound file once into raw stereo audio at the mixing rate, so that playback and
 * export can read any position quickly. Several files are decoded at the same time, playback and
 * waveforms can use a file while it is still being read, and reading stops as soon as nobody
 * wants the result.
 */
class MixLibrary(private val context: Context, private val directory: File) {
    /** One file being decoded, or already decoded. */
    private class Decode(val uri: String, file: File) {
        val pcm = GrowingPcm(file)
        val peaks = PeakTrack()

        /** True once the raw file exists and can be followed; false if there is no sound. */
        val opened = CompletableDeferred<Boolean>()
        val done = CompletableDeferred<File?>()
        val listeners = CopyOnWriteArrayList<() -> Unit>()

        @Volatile
        var fraction: Float? = null
        var holders = 0
        var job: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val permits = Semaphore(PARALLEL)
    private val decodes = HashMap<String, Decode>()
    private val stretchLock = Mutex()
    private val stretched = HashMap<String, File>()
    private val number = AtomicInteger()
    private val peakCache = PeakCache(File(context.cacheDir, "peaks"))

    private fun newFile(): File {
        directory.mkdirs()
        return File(directory, "sound-${number.getAndIncrement()}.pcm")
    }

    /** Joins the decoding of [uri], starting it if needed. Pair every call with [release]. */
    private fun acquire(uri: String): Decode = synchronized(decodes) {
        val found = decodes[uri]
        val decode = found ?: Decode(uri, newFile()).also { decodes[uri] = it }
        decode.holders++
        if (found == null) {
            val job = scope.launch { run(decode) }
            // A job stopped before it began has not told anyone waiting.
            job.invokeOnCompletion {
                if (!decode.done.isCompleted) {
                    decode.pcm.end()
                    decode.opened.cancel()
                    decode.done.cancel()
                }
            }
            decode.job = job
        }
        decode
    }

    private fun retain(decode: Decode) {
        synchronized(decodes) { decode.holders++ }
    }

    private fun release(decode: Decode) {
        synchronized(decodes) {
            if (--decode.holders > 0 || decode.done.isCompleted) return
            // Nobody is waiting any more, so the work stops.
            if (decodes[decode.uri] === decode) decodes.remove(decode.uri)
            decode.job?.cancel()
        }
    }

    private suspend fun run(decode: Decode) {
        val file = decode.pcm.file
        var complete = false
        var failure: Throwable? = null
        var chain: PcmChain? = null
        try {
            val parsed = Uri.parse(decode.uri)
            if (AudioDecoder.probe(context, parsed) == null) {
                decode.opened.complete(false)
                decode.done.complete(null)
                complete = true
                return
            }
            file.createNewFile()
            decode.opened.complete(true)
            permits.withPermit {
                AudioDecoder.decode(
                    context, parsed,
                    onProgress = { fraction ->
                        decode.fraction = fraction
                        decode.listeners.forEach { it() }
                    },
                    onFormat = { rate, channels ->
                        val stages = if (rate == Mixer.RATE) emptyList()
                        else listOf(ResampleStage(rate.toDouble(), Mixer.RATE.toDouble(), 2))
                        chain = PcmChain(channels, 2, stages, GrowingWriter(decode.pcm, decode.peaks))
                    },
                    onPcm = { data, n -> chain!!.write(data, n) },
                )
            }
            val finished = chain ?: throw MediaException("No audio could be decoded from this file.")
            finished.finish()
            finished.close()
            chain = null
            decode.pcm.end()
            // Completion and giving up are decided under one lock, so a file is never left behind.
            complete = synchronized(decodes) { decodes[decode.uri] === decode && decode.done.complete(file) }
            if (!complete) return
            identity(parsed)?.let { peakCache.save(it, decode.peaks) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failure = e
        } finally {
            chain?.close()
            if (!complete) {
                // Forgotten, so that a later request tries again.
                synchronized(decodes) { if (decodes[decode.uri] === decode) decodes.remove(decode.uri) }
                file.delete()
                decode.pcm.end(failure)
                if (failure != null) {
                    decode.opened.completeExceptionally(failure!!)
                    decode.done.completeExceptionally(failure!!)
                } else {
                    decode.opened.cancel()
                    decode.done.cancel()
                }
            }
        }
    }

    /** The whole of [uri] as raw audio, or null if it has no sound. */
    suspend fun raw(uri: String, progress: (Float?) -> Unit = {}): File? {
        val decode = acquire(uri)
        val listener = { progress(decode.fraction) }
        decode.listeners.add(listener)
        try {
            return decode.done.await()
        } finally {
            decode.listeners.remove(listener)
            release(decode)
        }
    }

    /**
     * Loudness peaks of a sound [durationUs] long, in [buckets] slices; empty if it has no sound.
     * A waveform measured before comes back at once. Otherwise [onPart] receives what is known
     * so far while the file is being read.
     */
    suspend fun outline(uri: String, durationUs: Long, buckets: Int, onPart: (FloatArray) -> Unit = {}): FloatArray {
        val saved = withContext(Dispatchers.IO) {
            identity(Uri.parse(uri))?.let { peakCache.load(it) }?.outline(durationUs, buckets)
        }
        if (saved != null) return saved
        val decode = acquire(uri)
        try {
            var shown = 0
            while (!decode.done.isCompleted) {
                withTimeoutOrNull(UPDATE_MS) { decode.done.join() }
                if (!decode.done.isCompleted && decode.peaks.size > shown) {
                    shown = decode.peaks.size
                    onPart(withContext(Dispatchers.Default) { decode.peaks.outline(durationUs, buckets) })
                }
            }
            if (decode.done.await() == null) return FloatArray(0)
            return withContext(Dispatchers.Default) { decode.peaks.outline(durationUs, buckets) }
        } finally {
            release(decode)
        }
    }

    /** What tells one version of a file from another, or null if that cannot be known. */
    private fun identity(uri: Uri): String? = try {
        if (uri.scheme == "file") {
            uri.path?.let { File(it) }?.takeIf { it.isFile }?.let { "$uri|${it.length()}|${it.lastModified()}" }
        } else {
            context.contentResolver.query(uri, null, null, null, null)?.use { row ->
                fun number(name: String): Long? {
                    val column = row.getColumnIndex(name)
                    return if (column < 0 || row.isNull(column)) null else row.getLong(column)
                }
                if (!row.moveToFirst()) null
                else {
                    val size = number(OpenableColumns.SIZE)
                    val changed = number("last_modified") ?: number("date_modified")
                    if (size == null || size <= 0) null else "$uri|$size|${changed ?: ""}"
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    /** A range played at another speed without changing its pitch. */
    private suspend fun stretch(base: File, need: SoundNeed): File = stretchLock.withLock {
        val key = "${need.uri}|${need.inUs}|${need.outUs}|${need.speed}"
        stretched[key]?.let { return@withLock it }
        val file = newFile()
        var complete = false
        try {
            RawPcmReader(base, 2).use { reader ->
                val chain = PcmChain(
                    2, 2, listOf(TimeStretchStage(Mixer.RATE, 2, need.speed.toDouble())), RawPcmWriter(file))
                chain.use {
                    reader.seek(Mixer.frames(need.inUs))
                    var left = Mixer.frames(need.outUs - need.inUs)
                    val buffer = ShortArray(8192)
                    while (left > 0) {
                        coroutineContext.ensureActive()
                        val n = reader.read(buffer)
                        if (n == 0) break
                        val use = min(left, n / 2L).toInt()
                        chain.write(buffer, use * 2)
                        left -= use
                    }
                    chain.finish()
                }
            }
            complete = true
        } finally {
            if (!complete) file.delete()
        }
        stretched[key] = file
        file
    }

    /**
     * Prepares the sound of a timeline. With [streaming], for playback, it returns without waiting
     * for files to be read to the end (except pieces whose speed changes at the same pitch); the
     * mixer's `ready` then says how far playback can go. Exports leave it off.
     */
    suspend fun mix(
        needs: List<SoundNeed>,
        streaming: Boolean = false,
        progress: (Float?) -> Unit = {},
    ): SoundMix {
        var made: SoundMix? = null
        var delivered = false
        try {
            val mix = withContext(Dispatchers.Default) { prepare(needs, streaming, progress).also { made = it } }
            delivered = true
            return mix
        } finally {
            // A caller that stopped waiting never receives the mix, so it is closed here.
            if (!delivered) made?.close()
        }
    }

    private suspend fun prepare(needs: List<SoundNeed>, streaming: Boolean, progress: (Float?) -> Unit): SoundMix {
        val held = LinkedHashMap<String, Decode>()
        val sources = ArrayList<PcmSource>()
        var complete = false
        // All the files start decoding together.
        needs.forEach { need -> held.getOrPut(need.uri) { acquire(need.uri) } }
        val listener = {
            val parts = held.values.map { if (it.done.isCompleted) 1f else it.fraction }
            progress(if (parts.any { it == null }) null else parts.sumOf { it!!.toDouble() }.toFloat() / parts.size)
        }
        try {
            held.values.forEach { it.listeners.add(listener) }
            val segments = needs.mapNotNull { need ->
                coroutineContext.ensureActive()
                val decode = held.getValue(need.uri)
                val changed = abs(need.speed - 1f) > 0.001f
                val keep = changed && need.keepPitch
                val source: PcmSource = if (streaming && !keep) {
                    if (!decode.opened.await()) return@mapNotNull null
                    if (decode.done.isCompleted) {
                        FilePcmSource(decode.done.await() ?: return@mapNotNull null)
                    } else {
                        val following = GrowingPcmSource(decode.pcm) { release(decode) }
                        retain(decode)
                        following
                    }
                } else {
                    val base = decode.done.await() ?: return@mapNotNull null
                    FilePcmSource(if (keep) stretch(base, need) else base)
                }
                sources.add(source)
                MixSegment(
                    source = source,
                    start = Mixer.frames(need.startUs),
                    length = Mixer.frames(need.durationUs),
                    sourceStart = if (keep) 0.0 else Mixer.frames(max(0, need.inUs)).toDouble(),
                    speed = if (keep) 1.0 else need.speed.toDouble(),
                    gain = need.gain,
                    fadeIn = Mixer.frames(need.fadeInUs),
                    fadeOut = Mixer.frames(need.fadeOutUs),
                )
            }
            complete = true
            return SoundMix(Mixer(segments), sources)
        } finally {
            if (!complete) sources.forEach { it.close() }
            held.values.forEach {
                it.listeners.remove(listener)
                release(it)
            }
        }
    }

    /** Encodes [lengthUs] of a mix. Silence fills any gap. */
    suspend fun write(mix: SoundMix, lengthUs: Long, sink: PcmSink, progress: (Float?) -> Unit = {}) =
        withContext(Dispatchers.Default) {
            val total = Mixer.frames(lengthUs)
            val buffer = ShortArray(4096 * 2)
            var at = 0L
            while (at < total) {
                ensureActive()
                val n = min(4096L, total - at).toInt()
                mix.mixer.render(at, buffer, n)
                sink.write(buffer, n * 2)
                at += n
                progress(at.toFloat() / total)
            }
            sink.finish()
        }

    /** Stops any reading and deletes the prepared files. */
    suspend fun clear() = withContext(NonCancellable) {
        val all = synchronized(decodes) { decodes.values.toList().also { decodes.clear() } }
        // All are told to stop before any is waited for.
        all.forEach { it.job?.cancel() }
        all.forEach {
            it.job?.join()
            it.pcm.file.delete()
        }
        stretchLock.withLock {
            stretched.values.forEach { it.delete() }
            stretched.clear()
        }
    }

    private companion object {
        /** Files decoded at the same time. */
        const val PARALLEL = 3
        const val UPDATE_MS = 150L
    }
}
