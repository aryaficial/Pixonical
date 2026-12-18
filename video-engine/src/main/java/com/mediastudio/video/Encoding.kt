package com.mediastudio.video

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.view.Surface
import com.mediastudio.audio.openTrack
import com.mediastudio.audio.intOr
import com.mediastudio.core.MediaException
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer

class VideoEncoder(val codec: MediaCodec, val surface: Surface, val hardware: Boolean) {
    fun release() {
        runCatching { codec.stop() }
        codec.release()
        surface.release()
    }
}

object Encoders {
    private fun isHardware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
        else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")

    private fun candidates(mime: String): List<MediaCodecInfo> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } }
            .sortedByDescending { isHardware(it) }

    /**
     * Adjusts a requested size to what an encoder accepts, preserving the aspect ratio when the
     * request exceeds the device limit.
     */
    fun supportedSize(mime: String, wanted: VideoSize): VideoSize {
        val list = candidates(mime)
        if (list.isEmpty()) throw MediaException("This device has no encoder for the chosen video format.")
        var scale = 1.0
        repeat(12) {
            for (info in list) {
                val caps = info.getCapabilitiesForType(mime).videoCapabilities ?: continue
                val w = VideoMath.even(wanted.width * scale, maxOf(2, caps.widthAlignment))
                val h = VideoMath.even(wanted.height * scale, maxOf(2, caps.heightAlignment))
                if (caps.isSizeSupported(w, h)) return VideoSize(w, h)
            }
            scale *= 0.85
        }
        throw MediaException("$wanted is not supported by this device. Choose a standard resolution.")
    }

    /** Starts the first encoder that accepts the settings, preferring hardware. */
    fun open(
        mime: String, size: VideoSize, bitrate: Int, fps: Int, softwareOnly: Boolean,
        keyFrameSeconds: Int = 2,
    ): VideoEncoder {
        var failure: Exception? = null
        for (info in candidates(mime)) {
            val hardware = isHardware(info)
            if (softwareOnly && hardware) continue
            val caps = info.getCapabilitiesForType(mime)
            val video = caps.videoCapabilities ?: continue
            if (!video.isSizeSupported(size.width, size.height)) continue
            var codec: MediaCodec? = null
            try {
                val format = MediaFormat.createVideoFormat(mime, size.width, size.height)
                format.setInteger(
                    MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                format.setInteger(
                    MediaFormat.KEY_BIT_RATE, video.bitrateRange.clamp(bitrate)
                )
                format.setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(1, 120))
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, keyFrameSeconds)
                val vbr = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                if (caps.encoderCapabilities?.isBitrateModeSupported(vbr) == true) {
                    format.setInteger(MediaFormat.KEY_BITRATE_MODE, vbr)
                }
                val c = MediaCodec.createByCodecName(info.name)
                codec = c
                c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = c.createInputSurface()
                c.start()
                return VideoEncoder(c, surface, hardware)
            } catch (e: Exception) {
                failure = e
                codec?.release()
            }
        }
        throw MediaException(
            "No video encoder accepted $size. Try a lower resolution or H.264.", failure
        )
    }
}

/** Copies compressed audio samples between [startUs] and [endUs] without re-encoding. */
class AudioPassthrough private constructor(
    private val extractor: MediaExtractor,
    val format: MediaFormat,
    private val endUs: Long,
) : Closeable {
    private val buffer = ByteBuffer.allocateDirect(maxOf(format.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 1 shl 20))
    private val info = MediaCodec.BufferInfo()
    private var done = false
    private var last = -1L

    /** Writes samples up to [untilUs] on the output timeline, which starts at [baseUs]. */
    fun write(muxer: MediaMuxer, track: Int, untilUs: Long, baseUs: Long) {
        while (!done) {
            val time = extractor.sampleTime
            if (time < 0 || time >= endUs) {
                done = true
                return
            }
            val out = (time - baseUs).coerceAtLeast(0)
            if (out > untilUs) return
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) {
                done = true
                return
            }
            val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else 0
            // The container requires strictly increasing audio times.
            if (out > last) {
                info.set(0, size, out, flags)
                muxer.writeSampleData(track, buffer, info)
                last = out
            }
            extractor.advance()
        }
    }

    override fun close() = extractor.release()

    companion object {
        fun fitsMp4(mime: String) = mime == MediaFormat.MIMETYPE_AUDIO_AAC ||
            mime == MediaFormat.MIMETYPE_AUDIO_AMR_NB || mime == MediaFormat.MIMETYPE_AUDIO_AMR_WB

        fun open(context: Context, uri: Uri, startUs: Long = 0, endUs: Long = Long.MAX_VALUE): AudioPassthrough? {
            val (extractor, format) = openTrack(context, uri, "audio/") ?: return null
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                while (extractor.sampleTime in 0 until startUs) {
                    if (!extractor.advance()) break
                }
            }
            return AudioPassthrough(extractor, format, endUs)
        }
    }
}

/** Moves encoder output into an MP4 file, interleaving the audio track. */
class Mp4Output(
    file: File,
    private val encoder: VideoEncoder,
    private val audio: AudioPassthrough?,
    rotation: Int,
    private val audioBaseUs: Long,
) : Closeable {
    private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var videoTrack = -1
    private var audioTrack = -1
    private var started = false
    private var lastVideoUs = 0L

    var frames = 0
        private set
    var ended = false
        private set

    init {
        muxer.setOrientationHint(rotation)
    }

    /** Writes whatever the encoder has ready. @return true if anything was produced. */
    fun drain(waitUs: Long): Boolean {
        var produced = false
        while (!ended) {
            val index = encoder.codec.dequeueOutputBuffer(info, if (produced) 0 else waitUs)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) break
            produced = true
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                videoTrack = muxer.addTrack(encoder.codec.outputFormat)
                if (audio != null) {
                    audioTrack = try {
                        muxer.addTrack(audio.format)
                    } catch (e: IllegalArgumentException) {
                        throw MediaException("This audio track cannot be stored in MP4. Turn off audio.", e)
                    } catch (e: IllegalStateException) {
                        throw MediaException("This audio track cannot be stored in MP4. Turn off audio.", e)
                    }
                }
                muxer.start()
                started = true
            } else if (index >= 0) {
                val data = encoder.codec.getOutputBuffer(index)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && started) {
                    data.position(info.offset)
                    data.limit(info.offset + info.size)
                    lastVideoUs = maxOf(lastVideoUs, info.presentationTimeUs)
                    val endFlag = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    muxer.writeSampleData(videoTrack, data, info)
                    frames++
                    audio?.write(muxer, audioTrack, lastVideoUs, audioBaseUs)
                    if (endFlag != 0) ended = true
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
                encoder.codec.releaseOutputBuffer(index, false)
            }
        }
        return produced
    }

    /** Signals the end of video, writes the remaining data and closes the file properly. */
    fun finish(durationUs: Long) {
        encoder.codec.signalEndOfInputStream()
        var idle = 0
        while (!ended) {
            if (drain(10_000)) idle = 0
            else if (++idle > 1000) throw MediaException("The video encoder stopped responding.")
        }
        if (!started || frames == 0) throw MediaException("No video frames were produced.")
        val end = maxOf(durationUs, lastVideoUs) + 200_000
        audio?.write(muxer, audioTrack, end, audioBaseUs)
        muxer.stop()
        started = false
    }

    override fun close() {
        runCatching { muxer.release() }
    }
}
