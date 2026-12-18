package com.mediastudio.video.timeline

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.MixPlayer
import com.mediastudio.audio.SoundMix
import com.mediastudio.audio.SoundNeed
import com.mediastudio.core.MediaException
import com.mediastudio.image.studio.PhotoRenderer
import com.mediastudio.video.EglEnv
import com.mediastudio.video.Gl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Real-time playback of a project on a window surface. Drawing happens on a private thread; all
 * public functions are called from the main thread.
 */
class VideoPreview(
    private val context: Context,
    private val renderer: PhotoRenderer,
    private val library: MixLibrary,
) {
    private val thread = HandlerThread("video-preview").apply { start() }
    private val handler = Handler(thread.looper)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val player = MixPlayer()

    private val mutablePosition = MutableStateFlow(0L)
    val position: StateFlow<Long> = mutablePosition
    private val mutablePlaying = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = mutablePlaying
    private val mutablePreparing = MutableStateFlow(false)
    /** Playback is waiting for sound that is still being read. */
    val preparing: StateFlow<Boolean> = mutablePreparing
    private val mutableProblem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = mutableProblem

    @Volatile
    private var project = VideoProject()

    @Volatile
    private var editing: Int? = null

    /** True once sound is running and the picture should follow it. */
    @Volatile
    private var following = false

    // Used on the drawing thread only.
    private var egl: EglEnv? = null
    private var compositor: Compositor? = null
    private var width = 0
    private var height = 0

    private var starting: Job? = null
    @Volatile
    private var mix: SoundMix? = null
    private var mixed: List<SoundNeed>? = null

    private val frame = object : Runnable {
        override fun run() {
            val screen = egl ?: return
            val drawer = compositor ?: return
            val started = SystemClock.elapsedRealtime()
            val current = project
            val live = following
            if (live) {
                mutablePosition.value = player.positionUs()
                mutablePreparing.value = player.buffering
                if (mix?.failure != null) {
                    following = false
                    mutableProblem.value = "The sound could not be read to the end."
                    scope.launch { pause() }
                    return
                }
            }
            val time = mutablePosition.value
            try {
                drawer.draw(current, time, width, height, editing) { Gl.screen(width, height) }
                screen.show()
                if (live) drawer.prepare(current, time)
            } catch (e: Exception) {
                following = false
                mutableProblem.value = (e as? MediaException)?.message ?: "This frame could not be shown."
                scope.launch { pause() }
                return
            }
            if (!live) return
            if (time >= current.durationUs) {
                following = false
                scope.launch { pause() }
            } else {
                val spent = SystemClock.elapsedRealtime() - started
                handler.postDelayed(this, max(1L, 33L - spent))
            }
        }
    }

    /** Draws again soon. Requests made while a frame is being drawn are combined. */
    private fun invalidate() {
        handler.removeCallbacks(frame)
        handler.post(frame)
    }

    fun attach(surface: Surface, width: Int, height: Int) {
        handler.post {
            closeScreen()
            try {
                val env = EglEnv(surface, recordable = false)
                egl = env
                compositor = Compositor(context, renderer)
                this.width = width
                this.height = height
            } catch (e: Exception) {
                mutableProblem.value = "The preview could not be started."
            }
        }
        invalidate()
    }

    fun resize(width: Int, height: Int) {
        handler.post {
            this.width = width
            this.height = height
        }
        invalidate()
    }

    /** Waits until the surface is no longer being used. */
    fun detach() {
        pause()
        val done = CountDownLatch(1)
        handler.post {
            closeScreen()
            done.countDown()
        }
        done.await(1500, TimeUnit.MILLISECONDS)
    }

    private fun closeScreen() {
        runCatching { compositor?.close() }
        compositor = null
        runCatching { egl?.release() }
        egl = null
    }

    fun show(next: VideoProject, editing: Int? = null) {
        val soundChanged = next.sounds() != mixed
        val shorter = next.durationUs
        if (playing.value && (next !== project) && soundChanged) pause()
        project = next
        this.editing = editing
        if (mutablePosition.value > shorter) mutablePosition.value = shorter
        invalidate()
    }

    fun seek(timeUs: Long) {
        if (playing.value) pause()
        mutableProblem.value = null
        mutablePosition.value = timeUs.coerceIn(0, project.durationUs)
        invalidate()
    }

    fun toggle() = if (playing.value) pause() else play()

    fun play() {
        val current = project
        if (current.durationUs <= 0 || playing.value) return
        mutableProblem.value = null
        if (mutablePosition.value >= current.durationUs - 50_000) mutablePosition.value = 0
        mutablePlaying.value = true
        starting = scope.launch {
            try {
                val needs = current.sounds()
                var ready = mix
                if (ready == null || needs != mixed || ready.failure != null) {
                    mutablePreparing.value = true
                    val next = library.mix(needs, streaming = true)
                    mix?.close()
                    mix = next
                    mixed = needs
                    ready = next
                }
                mutablePreparing.value = false
                player.play(ready, mutablePosition.value, current.durationUs)
                following = true
                invalidate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableProblem.value = (e as? MediaException)?.message ?: "Playback could not start."
                pause()
            }
        }
    }

    fun pause() {
        starting?.cancel()
        starting = null
        mutablePreparing.value = false
        if (following) mutablePosition.value = player.positionUs()
        following = false
        player.stop()
        mutablePlaying.value = false
    }

    /** Frees decoders, for example when the app leaves the screen. */
    fun suspendDecoders() {
        pause()
        handler.post { compositor?.releaseDecoders() }
    }

    fun release() {
        detach()
        scope.cancel()
        mix?.close()
        mix = null
        thread.quitSafely()
    }
}
