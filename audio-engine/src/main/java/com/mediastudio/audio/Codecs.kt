package com.mediastudio.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.mediastudio.core.MediaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioInfo(val mime: String, val sampleRate: Int, val channels: Int, val durationUs: Long)

fun MediaFormat.intOr(key: String, fallback: Int): Int = if (containsKey(key)) getInteger(key) else fallback
fun MediaFormat.longOr(key: String, fallback: Long): Long = if (containsKey(key)) getLong(key) else fallback

/** Opens a container and selects its first track whose type starts with [prefix]. */
fun openTrack(context: Context, uri: Uri, prefix: String): Pair<MediaExtractor, MediaFormat>? {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
    } catch (e: Exception) {
        extractor.release()
        throw MediaException("This media file is corrupted or its format is not supported.", e)
    }
    for (i in 0 until extractor.trackCount) {
        val format = extractor.getTrackFormat(i)
        if (format.getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true) {
            extractor.selectTrack(i)
            return extractor to format
        }
    }
    extractor.release()
    return null
}

object AudioDecoder {
    fun probe(context: Context, uri: Uri): AudioInfo? {
        val (extractor, format) = openTrack(context, uri, "audio/") ?: return null
        extractor.release()
        return describe(format)
    }

    /** What an audio track's format says about it. */
    fun describe(format: MediaFormat): AudioInfo {
        return AudioInfo(
            format.getString(MediaFormat.KEY_MIME)!!,
            format.intOr(MediaFormat.KEY_SAMPLE_RATE, 44100),
            format.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2),
            format.longOr(MediaFormat.KEY_DURATION, 0L),
        )
    }

    /**
     * Streams decoded 16-bit PCM between [startUs] and [endUs].
     * [onFormat] is called exactly once, before the first [onPcm].
     */
    suspend fun decode(
        context: Context,
        uri: Uri,
        startUs: Long = 0,
        endUs: Long = Long.MAX_VALUE,
        onProgress: (Float?) -> Unit = {},
        onFormat: (sampleRate: Int, channels: Int) -> Unit,
        onPcm: (ShortArray, Int) -> Unit,
        // The codec calls block, so several files can be read without holding up other work.
    ): Unit = withContext(Dispatchers.IO) {
        val (extractor, input) = openTrack(context, uri, "audio/")
            ?: throw MediaException("This file has no audio track.")
        var codec: MediaCodec? = null
        try {
            val mime = input.getString(MediaFormat.KEY_MIME)!!
            val duration = input.longOr(MediaFormat.KEY_DURATION, 0L)
            val until = minOf(endUs, if (duration > 0) duration else Long.MAX_VALUE)
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var rate = input.intOr(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = input.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var encoding = input.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            var announced = false
            var shorts = ShortArray(0)

            fun deliver(buffer: ByteBuffer, timeUs: Long) {
                if (!announced) {
                    announced = true
                    onFormat(rate, channels)
                }
                shorts = toShorts(buffer, encoding, shorts)
                var count = bytesToSamples(buffer.remaining(), encoding) / channels * channels
                // Trim to the requested range.
                var from = 0
                if (timeUs < startUs) {
                    from = ((startUs - timeUs) * rate / 1_000_000 * channels).coerceAtMost(count.toLong()).toInt()
                }
                if (until != Long.MAX_VALUE && endUs != Long.MAX_VALUE) {
                    val allowed = ((until - timeUs).coerceAtLeast(0) * rate / 1_000_000 * channels)
                    count = minOf(count.toLong(), allowed).toInt()
                }
                if (count > from) {
                    if (from > 0) shorts.copyInto(shorts, 0, from, count)
                    onPcm(shorts, count - from)
                }
                if (duration > 0) {
                    onProgress(((timeUs - startUs).toFloat() / (until - startUs).coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }

            if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                val buffer = ByteBuffer.allocateDirect(maxOf(input.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 1 shl 18))
                while (true) {
                    ensureActive()
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    val time = extractor.sampleTime
                    if (size < 0 || time >= endUs) break
                    buffer.position(0)
                    buffer.limit(size)
                    deliver(buffer, time)
                    extractor.advance()
                }
            } else {
                val decoder = try {
                    MediaCodec.createDecoderByType(mime)
                } catch (e: Exception) {
                    throw MediaException("This device cannot decode $mime audio.", e)
                }
                codec = decoder
                decoder.configure(input, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var ended = false
                var idle = 0
                // Nothing here waits while there is work to do: the decoder is given every buffer
                // it has room for and emptied of everything it has finished. Waiting after each
                // single buffer made long files take several times longer than the decoding itself.
                var progressed = true
                while (!ended) {
                    ensureActive()
                    val fed = !inputDone
                    while (!inputDone) {
                        val index = decoder.dequeueInputBuffer(0)
                        if (index < 0) break
                        val buffer = decoder.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        val time = extractor.sampleTime
                        if (size < 0 || time >= endUs) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, time, 0)
                            extractor.advance()
                        }
                        progressed = true
                    }
                    // Wait only if the last round achieved nothing.
                    var timeout = if (progressed || (fed && idle == 0)) 0L else 5_000L
                    progressed = false
                    while (true) {
                        val index = decoder.dequeueOutputBuffer(info, timeout)
                        timeout = 0
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val f = decoder.outputFormat
                            val newRate = f.intOr(MediaFormat.KEY_SAMPLE_RATE, rate)
                            val newChannels = f.intOr(MediaFormat.KEY_CHANNEL_COUNT, channels)
                            if (announced && (newRate != rate || newChannels != channels)) {
                                throw MediaException("The audio format changes mid-file, which is not supported.")
                            }
                            rate = newRate
                            channels = newChannels
                            encoding = f.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        } else if (index >= 0) {
                            progressed = true
                            if (info.size > 0) {
                                val buffer = decoder.getOutputBuffer(index)!!
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                deliver(buffer, info.presentationTimeUs)
                            }
                            decoder.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                ended = true
                                break
                            }
                        } else break
                    }
                    if (progressed) idle = 0
                    else if (++idle > 1200) throw MediaException("The audio decoder stopped responding.")
                }
            }
            if (!announced) throw MediaException("No audio could be decoded from this file.")
        } finally {
            codec?.let { runCatching { it.stop() }; it.release() }
            extractor.release()
        }
    }

    // Numeric values cover PCM encodings added after the minimum Android version.
    private const val PCM_24 = 21
    private const val PCM_32 = 22

    private fun bytesToSamples(bytes: Int, encoding: Int) = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> bytes
        AudioFormat.ENCODING_PCM_FLOAT, PCM_32 -> bytes / 4
        PCM_24 -> bytes / 3
        else -> bytes / 2
    }

    private fun toShorts(buffer: ByteBuffer, encoding: Int, reuse: ShortArray): ShortArray {
        val count = bytesToSamples(buffer.remaining(), encoding)
        val out = if (reuse.size >= count) reuse else ShortArray(count)
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> for (i in 0 until count) out[i] = (((b.get().toInt() and 255) - 128) shl 8).toShort()
            AudioFormat.ENCODING_PCM_FLOAT -> for (i in 0 until count) out[i] = PcmAdapter.clip(b.float * 32767f)
            PCM_24 -> for (i in 0 until count) {
                b.get()
                val low = b.get().toInt() and 255
                val high = b.get().toInt()
                out[i] = ((high shl 8) or low).toShort()
            }
            PCM_32 -> for (i in 0 until count) out[i] = (b.int shr 16).toShort()
            else -> b.asShortBuffer().get(out, 0, count)
        }
        return out
    }
}

/** Shared plumbing for feeding PCM into a MediaCodec audio encoder. */
abstract class CodecSink(
    format: MediaFormat,
    protected val sampleRate: Int,
    protected val channels: Int,
) : PcmSink {
    private val codec: MediaCodec = MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    private val info = MediaCodec.BufferInfo()
    protected var framesIn = 0L
        private set
    private var released = false

    init {
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw MediaException("This device cannot encode audio with these settings.", e)
        }
    }

    override fun write(samples: ShortArray, count: Int) {
        var offset = 0
        var stalls = 0
        while (offset < count) {
            var index = codec.dequeueInputBuffer(0)
            if (index < 0) {
                // The encoder may be waiting for its output to be collected.
                drain(false)
                index = codec.dequeueInputBuffer(5_000)
            }
            if (index >= 0) {
                stalls = 0
                val buffer = codec.getInputBuffer(index)!!
                buffer.clear()
                val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                val n = minOf(count - offset, shorts.remaining() / channels * channels)
                shorts.put(samples, offset, n)
                codec.queueInputBuffer(index, 0, n * 2, framesIn * 1_000_000 / sampleRate, 0)
                offset += n
                framesIn += n / channels
            } else if (++stalls > 600) {
                throw MediaException("The audio encoder stopped responding.")
            }
            drain(false)
        }
    }

    override fun finish() {
        var stalls = 0
        while (true) {
            val index = codec.dequeueInputBuffer(5_000)
            if (index >= 0) {
                codec.queueInputBuffer(
                    index, 0, 0, framesIn * 1_000_000 / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                break
            }
            drain(false)
            if (++stalls > 600) throw MediaException("The audio encoder stopped responding.")
        }
        drain(true)
        complete()
    }

    private fun drain(untilEnd: Boolean) {
        var stalls = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) 5_000 else 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onFormat(codec.outputFormat)
            } else if (index >= 0) {
                stalls = 0
                if (info.size > 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    onData(buffer, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!untilEnd) return
                if (++stalls > 600) throw MediaException("The audio encoder stopped responding.")
            }
        }
    }

    protected abstract fun onFormat(format: MediaFormat)
    protected abstract fun onData(buffer: ByteBuffer, info: MediaCodec.BufferInfo)
    protected abstract fun complete()
    protected abstract fun closeOutput()

    override fun close() {
        if (released) return
        released = true
        runCatching { codec.stop() }
        codec.release()
        closeOutput()
    }
}

private fun aacFormat(rate: Int, channels: Int) =
    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        val perChannel = if (rate >= 32000) 96_000 else if (rate >= 16000) 48_000 else 24_000
        setInteger(MediaFormat.KEY_BIT_RATE, if (channels == 1) perChannel else perChannel * 5 / 3)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
    }

/** AAC-LC in an MP4 (.m4a) container. */
class AacSink(file: File, sampleRate: Int, channels: Int) :
    CodecSink(aacFormat(sampleRate, channels), sampleRate, channels) {
    private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var track = -1
    private var started = false

    override fun onFormat(format: MediaFormat) {
        track = muxer.addTrack(format)
        muxer.start()
        started = true
    }

    override fun onData(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return
        if (started) muxer.writeSampleData(track, buffer, info)
    }

    override fun complete() {
        if (!started) throw MediaException("No audio was encoded.")
        muxer.stop()
        started = false
    }

    override fun closeOutput() {
        runCatching { muxer.release() }
    }
}

private fun flacFormat(rate: Int, channels: Int) =
    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, rate, channels).apply {
        setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        setInteger(MediaFormat.KEY_BIT_RATE, rate * channels * 16)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
    }

class FlacSink(private val file: File, sampleRate: Int, channels: Int) :
    CodecSink(flacFormat(sampleRate, channels), sampleRate, channels) {
    private val out = file.outputStream().buffered()
    private var headerWritten = false
    private var configHeader: ByteArray? = null

    override fun onFormat(format: MediaFormat) {
        format.getByteBuffer("csd-0")?.let { csd ->
            val copy = csd.duplicate()
            configHeader = ByteArray(copy.remaining()).also { copy.get(it) }
        }
    }

    override fun onData(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        if (!headerWritten) {
            val startsWithMagic = bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "fLaC"
            if (!startsWithMagic) {
                val header = configHeader ?: throw MediaException("The FLAC encoder produced no header.")
                out.write(header)
            }
            headerWritten = true
        }
        out.write(bytes)
    }

    override fun complete() {
        out.flush()
        RandomAccessFile(file, "rw").use { access ->
            val head = ByteArray(minOf(access.length(), 42L).toInt())
            access.readFully(head)
            if (FlacHeader.patchTotalSamples(head, framesIn)) {
                access.seek(0)
                access.write(head)
            }
        }
    }

    override fun closeOutput() = out.close()
}
