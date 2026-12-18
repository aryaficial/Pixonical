package com.mediastudio.app.camera

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.view.Surface
import java.io.File

/**
 * Records what the live picture shows: the graphics processor draws every finished frame (look, light, border)
 * into [input], and the hardware encoder turns that into video, so nothing is processed again afterwards.
 * Sound comes from the microphone. Frames are stamped by the caller with [nowNanos] minus [startNanos].
 */
class LiveRecorder(private val file: File, val width: Int, val height: Int, withAudio: Boolean, fps: Int = 30) {
    private val video: MediaCodec
    val input: Surface
    private val muxer: MediaMuxer
    private var audioCodec: MediaCodec? = null
    private var mic: AudioRecord? = null
    private val lock = Object()
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxing = false
    private var wroteVideo = false
    @Volatile private var open = true
    @Volatile private var failed = false
    val startNanos = System.nanoTime()
    private val threads = ArrayList<Thread>()

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (width.toLong() * height * 5).coerceIn(2_000_000L, 16_000_000L).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        input = video.createInputSurface()
        video.start()
        muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (withAudio) setUpAudio()
        threads += Thread({ drain(video, true) }, "live-video").apply { start() }
        audioCodec?.let { codec -> threads += Thread({ listen(codec) }, "live-audio").apply { start() } }
    }

    private fun setUpAudio() {
        try {
            val rate = 44100
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return
            val record = AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, minimum * 4,
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return
            }
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            record.startRecording()
            mic = record
            audioCodec = codec
        } catch (_: Exception) {
            // A clip without sound is better than no clip.
            mic?.release()
            mic = null
            audioCodec = null
        }
    }

    /** Reads the microphone and feeds the sound encoder, then drains it. */
    private fun listen(codec: MediaCodec) {
        val record = mic ?: return
        val buffer = ByteArray(4096)
        var samples = 0L
        var first = -1L
        val drainer = Thread({ drain(codec, false) }, "live-audio-out").apply { start() }
        try {
            while (open) {
                val got = record.read(buffer, 0, buffer.size)
                if (got <= 0) continue
                if (first < 0) first = (System.nanoTime() - startNanos) / 1000L
                var offset = 0
                while (offset < got) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index < 0) {
                        if (!open) break
                        continue
                    }
                    val room = codec.getInputBuffer(index) ?: continue
                    room.clear()
                    val n = minOf(room.remaining(), got - offset)
                    room.put(buffer, offset, n)
                    codec.queueInputBuffer(index, 0, n, first + samples * 1_000_000L / 44100L / 2L, 0)
                    samples += n / 2
                    offset += n
                }
            }
            // Tell the encoder the sound has ended.
            while (true) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, first.coerceAtLeast(0L) + samples * 1_000_000L / 44100L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
            }
        } catch (_: Exception) {
            failed = true
        }
        drainer.join(3000)
    }

    private fun drain(codec: MediaCodec, isVideo: Boolean) {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(lock) {
                            if (isVideo) videoTrack = muxer.addTrack(codec.outputFormat) else audioTrack = muxer.addTrack(codec.outputFormat)
                            startMuxer()
                        }
                    }
                    index >= 0 -> {
                        val data = codec.getOutputBuffer(index)
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (data != null && info.size > 0 && !config) {
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            synchronized(lock) {
                                // The muxer waits for both tracks; frames are held here by the codec until then.
                                while (!muxing && open && !failed) lock.wait(20)
                                if (muxing) {
                                    muxer.writeSampleData(if (isVideo) videoTrack else audioTrack, data, info)
                                    if (isVideo) wroteVideo = true
                                }
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        } catch (_: Exception) {
            failed = true
        }
    }

    private fun startMuxer() {
        val needAudio = audioCodec != null
        if (videoTrack >= 0 && (!needAudio || audioTrack >= 0) && !muxing) {
            muxer.start()
            muxing = true
            lock.notifyAll()
        }
    }

    /** The stamp for a frame drawn now, relative to the start of the clip. */
    fun stamp(): Long = System.nanoTime() - startNanos + 1L

    /** Ends the clip and closes the file. Call after nothing draws into [input] any more; it may take a moment. */
    fun finish(): Boolean {
        try {
            video.signalEndOfInputStream()
        } catch (_: Exception) {
            failed = true
        }
        open = false
        // The sound side needs its loop to see the flag; the video side ends with its end of stream.
        for (thread in threads) thread.join(4000)
        var usable: Boolean
        synchronized(lock) {
            usable = muxing && wroteVideo && !failed
            try {
                if (muxing) muxer.stop()
            } catch (_: Exception) {
                usable = false
            }
            try { muxer.release() } catch (_: Exception) {}
        }
        try { video.stop() } catch (_: Exception) {}
        video.release()
        audioCodec?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        mic?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        input.release()
        if (!usable) file.delete()
        return usable
    }
}
