package com.mediastudio.video

import kotlin.math.min
import kotlin.math.roundToInt

data class VideoSize(val width: Int, val height: Int) {
    override fun toString() = "$width × $height"
}

enum class VideoQuality(val label: String, val bitsPerPixel: Double) {
    LOW("Low", 0.045), MEDIUM("Medium", 0.085), HIGH("High", 0.15);

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

enum class ScaleMode(val label: String) { FIT("Fit (bars)"), CROP("Crop"), STRETCH("Stretch") }

object VideoMath {
    /** Common values of the shorter side. */
    val PRESETS = listOf(2160, 1440, 1080, 720, 480, 360, 240)

    fun even(value: Double, alignment: Int = 2): Int =
        ((value / alignment).roundToInt() * alignment).coerceAtLeast(alignment * 8)

    /** Scales so the shorter side equals [shortSide], keeping the aspect ratio. */
    fun forShortSide(source: VideoSize, shortSide: Int): VideoSize {
        val scale = shortSide.toDouble() / min(source.width, source.height)
        return VideoSize(even(source.width * scale), even(source.height * scale))
    }

    fun bitrate(size: VideoSize, fps: Double, quality: VideoQuality, hevc: Boolean): Int {
        val raw = size.width.toDouble() * size.height * fps.coerceIn(1.0, 120.0) * quality.bitsPerPixel
        return (if (hevc) raw * 0.65 else raw).toLong().coerceIn(150_000L, 80_000_000L).toInt()
    }

    /** Video bitrate that approaches a file size, or null if the target is too small. */
    fun bitrateForTarget(targetBytes: Long, durationSeconds: Double, audioBitrate: Int): Int? {
        if (durationSeconds <= 0) return null
        val total = targetBytes * 8.0 * 0.96 / durationSeconds // leave room for the container
        val video = total - audioBitrate
        return if (video < 100_000) null else video.coerceAtMost(80_000_000.0).toInt()
    }

    fun estimateBytes(videoBitrate: Int, audioBitrate: Int, durationSeconds: Double): Long =
        ((videoBitrate.toLong() + audioBitrate) * durationSeconds / 8 * 1.01).toLong()

    /** Quad scale (x, y) that places a source of [source] aspect inside an output of [target]. */
    fun quadScale(source: VideoSize, target: VideoSize, mode: ScaleMode): Pair<Float, Float> {
        if (mode == ScaleMode.STRETCH) return 1f to 1f
        val ratio = (source.width.toFloat() / source.height) / (target.width.toFloat() / target.height)
        val wider = ratio > 1f
        return if (mode == ScaleMode.FIT) {
            if (wider) 1f to 1f / ratio else ratio to 1f
        } else {
            if (wider) ratio to 1f else 1f to 1f / ratio
        }
    }
}

/** Which still pictures to take from a video. */
sealed interface FrameSelection {
    data class Single(val seconds: Float) : FrameSelection
    data class Every(val seconds: Float) : FrameSelection
    data class Count(val count: Int) : FrameSelection
}

object FrameTimes {
    const val LIMIT = 600

    /** Increasing times within the video; longer than [LIMIT] means too many were requested. */
    fun of(selection: FrameSelection, durationUs: Long): List<Long> {
        val last = (durationUs - 1_000).coerceAtLeast(0)
        return when (selection) {
            is FrameSelection.Single -> listOf((selection.seconds * 1_000_000L).toLong().coerceIn(0, last))
            is FrameSelection.Every -> {
                val step = (selection.seconds * 1_000_000L).toLong().coerceAtLeast(10_000)
                val n = (last / step + 1).coerceAtMost(LIMIT + 1L).toInt()
                List(n) { it * step }
            }
            is FrameSelection.Count -> {
                val n = selection.count.coerceIn(1, LIMIT + 1)
                // The middle of each equal section avoids black first and last frames.
                List(n) { ((it + 0.5) * durationUs / n).toLong().coerceIn(0, last) }.distinct()
            }
        }
    }
}

/** Lowers the frame rate by choosing which timestamps to keep. It never invents frames. */
class FrameDropper(targetFps: Int?) {
    private val interval = targetFps?.takeIf { it > 0 }?.let { 1_000_000.0 / it }
    private var next = Double.NaN

    fun keep(timeUs: Long): Boolean {
        val step = interval ?: return true
        if (next.isNaN()) {
            next = timeUs + step
            return true
        }
        // A small tolerance absorbs timestamp jitter.
        if (timeUs < next - step * 0.1) return false
        next += step
        if (next < timeUs) next = timeUs + step
        return true
    }
}

/** What to do when the next decoded frame arrives. All times are output times in microseconds. */
class FrameStep(
    /** Output frames to produce from the picture currently held, before the new one replaces it. */
    val held: List<Long>,
    /** Whether the new picture is needed at all. */
    val latch: Boolean,
    /** Output frames to produce from the new picture. */
    val fresh: List<Long>,
)

/** Maps decoded source frames (times start at 0) onto output frames. */
interface FrameTiming {
    fun next(sourceUs: Long): FrameStep

    /** Remaining output frames, drawn from the last picture. */
    fun finish(sourceEndUs: Long): List<Long> = emptyList()
}

/** Keeps each source frame once, optionally re-timed by [speed] and thinned to [maxFps]. */
class DirectTiming(private val speed: Double = 1.0, maxFps: Int? = null) : FrameTiming {
    private val dropper = FrameDropper(maxFps)
    private var last = -1L

    override fun next(sourceUs: Long): FrameStep {
        val time = (sourceUs / speed).toLong()
        val keep = time > last && dropper.keep(time)
        if (keep) last = time
        return FrameStep(emptyList(), keep, if (keep) listOf(time) else emptyList())
    }
}

/**
 * Produces output frames at the times given by [slot] (increasing; null when there are no more),
 * each showing the source frame nearest in time. Frames repeat or drop as needed; nothing is
 * interpolated.
 */
class SlotTiming(private val slot: (Int) -> Long?) : FrameTiming {
    private var index = 0
    private var previous = -1L

    private fun take(until: Long, inclusive: Boolean): List<Long> {
        val result = ArrayList<Long>()
        while (true) {
            val time = slot(index) ?: break
            if (time > until || (!inclusive && time == until)) break
            result.add(time)
            index++
        }
        return result
    }

    override fun next(sourceUs: Long): FrameStep {
        val held = if (previous < 0) emptyList() else take((previous + sourceUs) / 2, true)
        previous = sourceUs
        return FrameStep(held, true, emptyList())
    }

    override fun finish(sourceEndUs: Long): List<Long> =
        if (previous < 0) emptyList() else take(maxOf(sourceEndUs, previous + 1), false)

    companion object {
        fun atRate(fps: Double) = SlotTiming { (it * 1_000_000.0 / fps).toLong() }
    }
}
