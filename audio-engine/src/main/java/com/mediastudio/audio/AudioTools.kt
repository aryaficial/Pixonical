package com.mediastudio.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.ProcessingMode
import com.mediastudio.core.SourceFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

enum class AudioOutput(val label: String) {
    ORIGINAL("Original (no re-encode)"), M4A("AAC (.m4a)"), WAV("WAV"), FLAC("FLAC");

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

data class DenoiseParams(
    val strength: Float = 0.75f,
    /** 0 disables the filter. */
    val highPassHz: Int = 80,
    val lowPassHz: Int = 0,
    /** Gate threshold in dBFS, or null for no gate. */
    val gateDb: Float? = null,
    /** Seconds of a noise-only passage; null estimates noise automatically. */
    val noiseRange: ClosedFloatingPointRange<Float>? = null,
    /** Also turns down everything between spoken words. */
    val voiceOnly: Boolean = false,
)

class DenoisePreview(val original: File, val processed: File)

class AudioTools(internal val context: Context) {

    // ---------------------------------------------------------------- extraction / conversion

    /** Extracts or converts the audio of a video or audio file into the job's output. */
    suspend fun convert(job: JobContext, source: SourceFile, wanted: AudioOutput): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Reading audio track")
        val info = AudioDecoder.probe(context, source.uri) ?: throw MediaException("This file has no audio track.")
        val base = Format.baseName(source.name)
        val copyExtension = copyExtension(info.mime)

        val copy = when (wanted) {
            AudioOutput.ORIGINAL -> copyExtension != null
            AudioOutput.M4A -> info.mime == MediaFormat.MIMETYPE_AUDIO_AAC
            else -> false
        }
        if (copy) {
            val extension = copyExtension!!
            val file = job.newOutput("$base.$extension")
            job.progress.stage("Copying audio stream")
            copyStream(job, source.uri, file, extension)
            job.note("The original audio was copied without re-encoding.")
            return@withContext
        }
        val format = if (wanted == AudioOutput.ORIGINAL) {
            job.note("This audio type cannot be copied directly, so it was converted to AAC.")
            AudioOutput.M4A
        } else wanted
        val extension = when (format) {
            AudioOutput.WAV -> "wav"
            AudioOutput.FLAC -> "flac"
            else -> "m4a"
        }
        val file = job.newOutput("$base.$extension")
        job.progress.stage("Converting to ${extension.uppercase()}")
        transcode(job, source.uri, file, format)
    }

    internal fun copyExtension(mime: String): String? = when (mime) {
        MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB -> "m4a"
        MediaFormat.MIMETYPE_AUDIO_MPEG -> "mp3"
        MediaFormat.MIMETYPE_AUDIO_VORBIS -> "weba"
        MediaFormat.MIMETYPE_AUDIO_OPUS -> if (Build.VERSION.SDK_INT >= 29) "weba" else null
        else -> null
    }

    internal suspend fun copyStream(
        job: JobContext, uri: Uri, target: File, extension: String,
        startUs: Long = 0, endUs: Long = Long.MAX_VALUE,
    ) {
        val (extractor, format) = openTrack(context, uri, "audio/")
            ?: throw MediaException("This file has no audio track.")
        var muxer: MediaMuxer? = null
        val raw = if (extension == "mp3") target.outputStream().buffered() else null
        try {
            val duration = format.longOr(MediaFormat.KEY_DURATION, 0)
            var track = 0
            if (raw == null) {
                val container = if (extension == "weba") MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                val m = MediaMuxer(target.absolutePath, container)
                muxer = m
                track = m.addTrack(format)
                m.start()
            }
            val buffer = ByteBuffer.allocateDirect(maxOf(format.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 1 shl 20))
            val info = MediaCodec.BufferInfo()
            var first = -1L
            var written = 0
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val span = (minOf(endUs, if (duration > 0) duration else endUs) - startUs).coerceAtLeast(1)
            while (true) {
                coroutineContext.ensureActive()
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val time = extractor.sampleTime
                if (time >= endUs) break
                if (time < startUs) {
                    extractor.advance()
                    continue
                }
                if (first < 0) first = time
                if (raw != null) {
                    // MP3 frames are self-contained, so they can be concatenated directly.
                    val bytes = ByteArray(size)
                    buffer.position(0)
                    buffer.get(bytes)
                    raw.write(bytes)
                } else {
                    val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    info.set(0, size, (time - first).coerceAtLeast(0), flags)
                    muxer!!.writeSampleData(track, buffer, info)
                }
                written++
                if (duration > 0) job.progress.update(((time - startUs).toFloat() / span).coerceIn(0f, 1f))
                extractor.advance()
            }
            if (written == 0) throw MediaException("The audio track is empty.")
            muxer?.stop()
        } finally {
            raw?.close()
            runCatching { muxer?.release() }
            extractor.release()
        }
    }

    /** Re-encodes audio; also used by the video engine to produce MP4-compatible audio. */
    suspend fun transcode(job: JobContext, uri: Uri, target: File, format: AudioOutput) {
        var sink: PcmSink? = null
        try {
            AudioDecoder.decode(
                context, uri,
                onProgress = { job.progress.update(it) },
                onFormat = { rate, channels ->
                    sink = createSink(job, target, format, rate, channels)
                },
                onPcm = { data, n -> sink!!.write(data, n) },
            )
            sink!!.finish()
        } finally {
            sink?.close()
        }
    }

    internal fun createSink(job: JobContext, target: File, format: AudioOutput, rate: Int, channels: Int): PcmSink {
        if (format == AudioOutput.WAV) return WavWriter(target, rate, channels)
        val factor = if (format == AudioOutput.FLAC) 1 else PcmAdapter.factorFor(rate)
        val outChannels = minOf(channels, 2)
        if (outChannels != channels) job.note("Surround audio was mixed down to stereo.")
        if (factor > 1) job.note("Sample rate reduced to ${rate / factor} Hz for AAC.")
        val encoder = if (format == AudioOutput.FLAC) FlacSink(target, rate, outChannels)
        else AacSink(target, rate / factor, outChannels)
        return PcmAdapter(encoder, channels, factor)
    }

    /** "Original" keeps lossless output for lossless input and uses AAC otherwise. */
    internal fun resolve(format: AudioOutput, uri: Uri): AudioOutput {
        if (format != AudioOutput.ORIGINAL) return format
        return when (AudioDecoder.probe(context, uri)?.mime) {
            MediaFormat.MIMETYPE_AUDIO_RAW -> AudioOutput.WAV
            MediaFormat.MIMETYPE_AUDIO_FLAC -> AudioOutput.FLAC
            else -> AudioOutput.M4A
        }
    }

    internal fun extensionOf(format: AudioOutput) = when (format) {
        AudioOutput.WAV -> "wav"
        AudioOutput.FLAC -> "flac"
        else -> "m4a"
    }

    // ---------------------------------------------------------------- noise removal

    suspend fun denoise(
        job: JobContext, source: SourceFile, params: DenoiseParams, format: AudioOutput, mode: ProcessingMode,
    ): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Decoding")
        val raw = File(job.tempDir, "input.pcm")
        val (rate, channels) = decodeToRaw(source.uri, raw, 0, Long.MAX_VALUE) { job.progress.update(it) }

        job.progress.stage("Estimating noise")
        val profile = noiseProfile(source.uri, raw, job.tempDir, rate, channels, params, mode)
        if (profile.all { it == 0f }) job.note("No noise could be measured; only filters were applied.")

        val output = resolve(format, source.uri)
        val extension = extensionOf(output)
        val target = job.newOutput("${Format.baseName(source.name)}-clean.$extension")
        job.progress.stage("Reducing noise")
        val lowered = createSink(job, target, output, rate, channels).use { sink ->
            val change = render(raw, job.tempDir, sink, rate, channels, profile, params) { job.progress.update(it) }
            sink.finish()
            change
        }
        job.note(
            if (lowered >= 1f) "The background is about ${lowered.toInt()} dB quieter."
            else "Little background noise could be removed. For speech, try Voice focus."
        )
    }

    /** Writes a noise reduced copy of a whole file into [target] as WAV, for use inside an editor. */
    suspend fun cleaned(
        job: JobContext, uri: Uri, params: DenoiseParams, target: File, mode: ProcessingMode,
    ): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Decoding")
        val raw = File(job.tempDir, "input.pcm")
        val (rate, channels) = decodeToRaw(uri, raw, 0, Long.MAX_VALUE) { job.progress.update(it) }
        job.progress.stage("Estimating noise")
        val profile = noiseProfile(uri, raw, job.tempDir, rate, channels, params, mode)
        job.progress.stage("Reducing noise")
        WavWriter(target, rate, channels).use { writer ->
            render(raw, job.tempDir, writer, rate, channels, profile, params) { job.progress.update(it) }
            writer.finish()
        }
        raw.delete()
    }

    /** Renders a short excerpt twice, untouched and cleaned, for A/B listening. */
    suspend fun preview(
        source: SourceFile, dir: File, startSeconds: Float, params: DenoiseParams, mode: ProcessingMode,
    ): DenoisePreview = withContext(Dispatchers.Default) {
        val raw = File(dir, "preview.pcm")
        val start = (startSeconds * 1_000_000).toLong()
        val (rate, channels) = decodeToRaw(source.uri, raw, start, start + 12_000_000) {}
        val profile = noiseProfile(source.uri, raw, dir, rate, channels, params, mode)
        val stamp = System.nanoTime()
        val original = File(dir, "original-$stamp.wav")
        val processed = File(dir, "processed-$stamp.wav")
        WavWriter(original, rate, channels).use { writer ->
            RawPcmReader(raw, channels).use { reader ->
                val buffer = ShortArray(4096 * channels)
                while (true) {
                    val n = reader.read(buffer)
                    if (n == 0) break
                    writer.write(buffer, n)
                }
            }
            writer.finish()
        }
        WavWriter(processed, rate, channels).use { writer ->
            render(raw, dir, writer, rate, channels, profile, params) {}
            writer.finish()
        }
        raw.delete()
        DenoisePreview(original, processed)
    }

    internal suspend fun decodeToRaw(
        uri: Uri, target: File, startUs: Long, endUs: Long, onProgress: (Float?) -> Unit,
    ): Pair<Int, Int> {
        var rate = 0
        var channels = 0
        RawPcmWriter(target).use { writer ->
            AudioDecoder.decode(
                context, uri, startUs, endUs, onProgress,
                onFormat = { r, c -> rate = r; channels = c },
                onPcm = { data, n -> writer.write(data, n) },
            )
            writer.finish()
            if (writer.samplesWritten == 0L) throw MediaException("There is no audio in the selected range.")
        }
        return rate to channels
    }

    private suspend fun noiseProfile(
        uri: Uri, raw: File, dir: File, rate: Int, channels: Int, params: DenoiseParams, mode: ProcessingMode,
    ): FloatArray {
        val size = SpectralDenoiser.frameSizeFor(rate)
        val range = params.noiseRange
        val file = if (range != null) {
            val excerpt = File(dir, "noise.pcm")
            val format = decodeToRaw(
                uri, excerpt, (range.start * 1_000_000).toLong(), (range.endInclusive * 1_000_000).toLong()
            ) {}
            if (format != rate to channels) throw MediaException("The noise region could not be read.")
            excerpt
        } else raw

        RawPcmReader(file, channels).use { reader ->
            if (reader.totalFrames < size) {
                if (range != null) throw MediaException("Choose a noise region of at least 0.1 seconds.")
                return FloatArray(size / 2 + 1)
            }
            val step = if (mode == ProcessingMode.FAST) size.toLong() else size / 2L
            val frames = (reader.totalFrames - size) / step + 1
            val keep = if (range != null) null else (frames / 10).toInt().coerceIn(4, 300)
            val profiler = NoiseProfiler(size, keep)
            val buffer = ShortArray(size * channels)
            val data = List(channels) { FloatArray(size) }
            for (f in 0 until frames) {
                coroutineContext.ensureActive()
                reader.seek(f * step)
                if (reader.read(buffer) < buffer.size) break
                for (c in 0 until channels) {
                    for (i in 0 until size) data[c][i] = buffer[i * channels + c] / 32768f
                }
                profiler.add(data)
            }
            return profiler.profile()
        }
    }

    /** Cleans [raw] into [sink] and returns by how many dB the background went down. */
    private suspend fun render(
        raw: File, dir: File, sink: PcmSink, rate: Int, channels: Int, profile: FloatArray, params: DenoiseParams,
        onProgress: (Float) -> Unit,
    ): Float {
        val before = BackgroundLevel(rate * channels)
        RawPcmReader(raw, channels).use { reader ->
            val buffer = ShortArray(8192 * channels)
            while (true) {
                val n = reader.read(buffer)
                if (n == 0) break
                before.add(buffer, n)
            }
        }
        val after = BackgroundLevel(rate * channels)
        val counted = object : PcmSink by sink {
            override fun write(data: ShortArray, count: Int) {
                after.add(data, count)
                sink.write(data, count)
            }
        }
        if (!params.voiceOnly) {
            process(raw, counted, rate, channels, profile, params, null, onProgress)
        } else {
            // Pass one finds the main voice in the whole recording; pass two cleans everything that is not it.
            val track = VoiceTrack(rate, params.strength)
            RawPcmReader(raw, channels).use { reader ->
                val buffer = ShortArray(8192 * channels)
                val mono = FloatArray(8192)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = reader.read(buffer)
                    if (n == 0) break
                    val frames = n / channels
                    for (i in 0 until frames) {
                        var v = 0f
                        for (c in 0 until channels) v += buffer[i * channels + c]
                        mono[i] = v / channels / 32768f
                    }
                    track.listen(mono, frames)
                }
            }
            process(raw, counted, rate, channels, profile, params, track) { onProgress(it) }
        }
        return before.db() - after.db()
    }

    private suspend fun process(
        raw: File, sink: PcmSink, rate: Int, channels: Int, profile: FloatArray, params: DenoiseParams,
        track: VoiceTrack?, onProgress: (Float) -> Unit,
    ) {
        val size = SpectralDenoiser.frameSizeFor(rate)
        // A region picked by the user is trusted as it is; otherwise the noise is tracked as it changes.
        val adaptive = params.noiseRange == null
        val denoisers = List(channels) { SpectralDenoiser(size, profile, params.strength, rate, adaptive, track?.shaper()) }
        val highPass = if (params.highPassHz > 0) {
            List(channels) { Biquad.highPass(params.highPassHz.toDouble(), rate) }
        } else null
        val lowPass = if (params.lowPassHz > 0) {
            List(channels) { Biquad.lowPass(params.lowPassHz.toDouble(), rate) }
        } else null
        val gates = params.gateDb?.let { db -> List(channels) { NoiseGate(db, rate) } }

        fun emit(outputs: List<FloatArray>) {
            val frames = outputs[0].size
            if (frames == 0) return
            val interleaved = ShortArray(frames * channels)
            for (c in 0 until channels) {
                gates?.get(c)?.process(outputs[c], frames)
                for (i in 0 until frames) interleaved[i * channels + c] = PcmAdapter.clip(outputs[c][i] * 32768f)
            }
            sink.write(interleaved, interleaved.size)
        }

        if (adaptive) {
            RawPcmReader(raw, channels).use { reader ->
                val frames = minOf(reader.totalFrames, rate * 6L).toInt()
                val opening = ShortArray(frames * channels)
                val read = reader.read(opening) / channels
                for (c in 0 until channels) {
                    val data = FloatArray(read) { opening[it * channels + c] / 32768f }
                    if (params.highPassHz > 0) {
                        Biquad.highPass(params.highPassHz.toDouble(), rate).process(data, read)
                    }
                    if (params.lowPassHz > 0) Biquad.lowPass(params.lowPassHz.toDouble(), rate).process(data, read)
                    denoisers[c].prime(data, read)
                }
            }
        }

        RawPcmReader(raw, channels).use { reader ->
            val buffer = ShortArray(8192 * channels)
            var done = 0L
            while (true) {
                coroutineContext.ensureActive()
                val n = reader.read(buffer)
                if (n == 0) break
                val frames = n / channels
                emit(List(channels) { c ->
                    val data = FloatArray(frames) { buffer[it * channels + c] / 32768f }
                    highPass?.get(c)?.process(data, frames)
                    lowPass?.get(c)?.process(data, frames)
                    denoisers[c].process(data, frames)
                })
                done += frames
                onProgress(done.toFloat() / reader.totalFrames)
            }
            emit(denoisers.map { it.finish() })
        }
    }
}
