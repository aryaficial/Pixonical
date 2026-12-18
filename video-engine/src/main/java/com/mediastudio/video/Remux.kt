package com.mediastudio.video

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.mediastudio.audio.intOr
import com.mediastudio.audio.openTrack
import com.mediastudio.core.MediaException
import com.mediastudio.core.Progress
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ensureActive

/** One piece of a lossless copy. [audio] may point at a converted copy of the clip's sound. */
class RemuxClip(val video: Uri, val audio: Uri?, val startUs: Long = 0, val endUs: Long = Long.MAX_VALUE)

/**
 * Copies compressed samples into a new file without re-encoding: used to cut, mute and join. Cuts
 * can only begin on a key frame.
 */
object Remuxer {
    class Result(
        /** Where the first clip really starts, in its own timeline. */
        val actualStartUs: Long,
        val durationUs: Long,
    )

    fun run(
        context: Context, clips: List<RemuxClip>, target: File, webm: Boolean, rotation: Int,
        coroutine: CoroutineContext, progress: Progress,
    ): Result {
        val container = if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        val muxer = MediaMuxer(target.absolutePath, container)
        var videoTrack = -1
        var audioTrack = -1
        var started = false
        var offset = 0L
        var actualStart = 0L
        var lastAudio = -1L
        try {
            muxer.setOrientationHint(rotation)
            val info = MediaCodec.BufferInfo()
            var buffer = ByteBuffer.allocateDirect(1 shl 22)
            clips.forEachIndexed { index, clip ->
                var video: MediaExtractor? = null
                var audio: MediaExtractor? = null
                try {
                    val (v, videoFormat) = openTrack(context, clip.video, "video/")
                        ?: throw MediaException("A file has no video track.")
                    video = v
                    val sound = clip.audio?.let { openTrack(context, it, "audio/") }
                    audio = sound?.first
                    if (!started) {
                        try {
                            videoTrack = muxer.addTrack(videoFormat)
                            sound?.let { audioTrack = muxer.addTrack(it.second) }
                        } catch (e: IllegalArgumentException) {
                            throw MediaException("This video format cannot be copied without re-encoding.", e)
                        } catch (e: IllegalStateException) {
                            throw MediaException("This video format cannot be copied without re-encoding.", e)
                        }
                        muxer.start()
                        started = true
                    }
                    val needed = maxOf(
                        videoFormat.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0),
                        videoFormat.intOr(MediaFormat.KEY_WIDTH, 0) * videoFormat.intOr(MediaFormat.KEY_HEIGHT, 0) * 3 / 2,
                    )
                    if (needed > buffer.capacity()) buffer = ByteBuffer.allocateDirect(needed)

                    val first = v.sampleTime.coerceAtLeast(0)
                    if (clip.startUs > 0) v.seekTo(first + clip.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    val base = v.sampleTime.coerceAtLeast(0)
                    if (index == 0) actualStart = base - first
                    val end = if (clip.endUs == Long.MAX_VALUE) Long.MAX_VALUE else first + clip.endUs
                    audio?.let { a ->
                        if (base > 0) a.seekTo(base, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        while (a.sampleTime in 0 until base) if (!a.advance()) break
                    }
                    val duration = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                        videoFormat.getLong(MediaFormat.KEY_DURATION)
                    } else 0L
                    val expected = (minOf(end - base, first + duration - base)).coerceAtLeast(1)

                    var videoEnd = 0L
                    var previous = 0L
                    var gap = 33_333L
                    var written = 0
                    fun pending(e: MediaExtractor?): Long {
                        val time = e?.sampleTime ?: -1
                        return if (time < 0 || time >= end) Long.MAX_VALUE else time
                    }
                    // Video is written first so its end bounds the audio.
                    var videoDone = false
                    while (true) {
                        coroutine.ensureActive()
                        val vt = if (videoDone) Long.MAX_VALUE else pending(v)
                        val at = pending(audio)
                        if (vt == Long.MAX_VALUE) videoDone = true
                        if (videoDone && at == Long.MAX_VALUE) break
                        val useVideo = !videoDone && vt <= at
                        val source = if (useVideo) v else audio!!
                        // Sound running past the picture would overlap the next clip.
                        if (!useVideo && videoDone && at - base >= videoEnd) break
                        buffer.clear()
                        val size = source.readSampleData(buffer, 0)
                        if (size < 0) {
                            if (useVideo) {
                                videoDone = true
                            } else {
                                audio?.release()
                                audio = null
                            }
                            continue
                        }
                        val time = source.sampleTime
                        val out = offset + (time - base).coerceAtLeast(0)
                        val flags = if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        info.set(0, size, out, flags)
                        if (useVideo) {
                            muxer.writeSampleData(videoTrack, buffer, info)
                            val step = time - base - previous
                            if (step in 1..200_000) gap = step
                            previous = time - base
                            videoEnd = maxOf(videoEnd, time - base + gap)
                            written++
                            progress.update(((index + (time - base).toFloat() / expected) / clips.size).coerceIn(0f, 1f))
                        } else if (audioTrack >= 0 && out > lastAudio) {
                            muxer.writeSampleData(audioTrack, buffer, info)
                            lastAudio = out
                        }
                        source.advance()
                    }
                    if (written == 0) throw MediaException("The selected range contains no video frames.")
                    offset += videoEnd
                } finally {
                    video?.release()
                    audio?.release()
                }
            }
            muxer.stop()
            return Result(actualStart, offset)
        } finally {
            runCatching { muxer.release() }
        }
    }
}
