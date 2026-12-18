package com.mediastudio.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.mediastudio.core.MediaException
import kotlin.math.max
import kotlin.math.min

/** Plays a [SoundMix]. The playback position is the clock the video preview follows. */
class MixPlayer {
    private class Run(val track: AudioTrack, val fromUs: Long, val endUs: Long) {
        @Volatile
        var running = true

        @Volatile
        var waiting = false
        var thread: Thread? = null
    }

    private var run: Run? = null

    val playing: Boolean get() = run != null

    /** Whether playback is holding for a file that is still being read. */
    val buffering: Boolean get() = run?.waiting == true

    @Synchronized
    fun play(mix: SoundMix, fromUs: Long, endUs: Long) {
        stop()
        val minimum = AudioTrack.getMinBufferSize(
            Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val bytes = max(minimum, Mixer.RATE / 5 * 4)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(Mixer.RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                )
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: UnsupportedOperationException) {
            throw MediaException("Sound could not be played on this device.", e)
        }
        val next = Run(track, fromUs, endUs)
        next.thread = Thread({
            var at = Mixer.frames(fromUs)
            // Silence after the end makes sure very short pieces start and finish.
            val last = Mixer.frames(endUs) + bytes / 4
            val buffer = ShortArray(2048 * 2)
            track.play()
            while (next.running && at < last) {
                val n = min(2048L, last - at).toInt()
                // A file that is still being decoded is waited for; the position holds meanwhile.
                if (!mix.mixer.ready(at, n)) {
                    next.waiting = true
                    Thread.sleep(5)
                    continue
                }
                next.waiting = false
                mix.mixer.render(at, buffer, n)
                var written = 0
                while (next.running && written < n * 2) {
                    val result = track.write(buffer, written, n * 2 - written)
                    if (result < 0) return@Thread
                    if (result == 0) Thread.sleep(5)
                    written += result
                }
                at += n
            }
        }, "mix-player").apply { start() }
        run = next
    }

    /** The position being heard now. */
    @Synchronized
    fun positionUs(): Long {
        val current = run ?: return 0
        val frames = current.track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        return min(current.endUs, current.fromUs + Mixer.timeUs(frames))
    }

    @Synchronized
    fun stop() {
        val current = run ?: return
        run = null
        current.running = false
        runCatching { current.track.pause() }
        runCatching { current.track.flush() }
        // Stopping the track releases a blocked write.
        runCatching { current.track.stop() }
        current.thread?.join(500)
        current.track.release()
    }
}
