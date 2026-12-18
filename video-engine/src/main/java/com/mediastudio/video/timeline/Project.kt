package com.mediastudio.video.timeline

import com.mediastudio.image.studio.EffectUse
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.Look
import com.mediastudio.image.Region
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A video or still picture file. [width] and [height] are as displayed, after rotation. */
data class MediaRef(
    val uri: String,
    val name: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    val durationUs: Long = 0,
    /** Clockwise quarter turns, in degrees, needed to show stored video frames upright. */
    val rotation: Int = 0,
    val hasAudio: Boolean = false,
)

enum class Fit(val label: String) { FIT("Fit"), FILL("Fill") }

/** How a clip's picture sits in the frame. Offsets are fractions of the frame size. */
data class Framing(
    val crop: Region = Region.FULL,
    val fit: Fit = Fit.FIT,
    val scale: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val rotation: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
)

enum class AnimKind(val label: String) {
    NONE("None"), FADE("Fade"), SLIDE_LEFT("Slide left"), SLIDE_RIGHT("Slide right"),
    SLIDE_UP("Slide up"), SLIDE_DOWN("Slide down"), ZOOM_IN("Grow"), ZOOM_OUT("Shrink"),
    POP("Pop"), BOUNCE("Bounce"), SPIN("Spin"), FLIP("Flip"), WIPE("Wipe"),
}

data class Animation(val kind: AnimKind = AnimKind.NONE, val durationUs: Long = 500_000)

/** Movements that go on for as long as the item is shown, as opposed to the one-off arrival and leaving. */
enum class LoopKind(val label: String) {
    NONE("None"), PULSE("Pulse"), HEARTBEAT("Heartbeat"), FLOAT("Float"), SWAY("Sway"), WOBBLE("Wobble"),
    SHAKE("Shake"), SPIN("Spin"), FLICKER("Flicker"), DRIFT("Drift"), JELLY("Jelly"), BREATHE("Breathe"),
}

/** [speed] is the number of times the movement is repeated each second. */
data class Loop(val kind: LoopKind = LoopKind.NONE, val speed: Float = 1f)

enum class TransitionType(val label: String) {
    DISSOLVE("Dissolve"), FADE_BLACK("Dip black"), FADE_WHITE("Flash"), SLIDE_LEFT("Slide left"),
    SLIDE_RIGHT("Slide right"), SLIDE_UP("Slide up"), SLIDE_DOWN("Slide down"), WIPE_LEFT("Wipe left"),
    WIPE_RIGHT("Wipe right"), WIPE_UP("Wipe up"), WIPE_DOWN("Wipe down"), ZOOM("Zoom"),
    CIRCLE("Circle"), SPIN("Spin"), PIXELATE("Pixelate"), GLITCH("Glitch"), BLUR("Blur"),
}

data class Transition(val type: TransitionType, val durationUs: Long = 600_000)

/** The clip a reversed clip was made from, so reversing can be undone. */
data class ReverseOrigin(val media: MediaRef, val inUs: Long, val outUs: Long)

data class Clip(
    val id: Int,
    val media: MediaRef,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val framing: Framing = Framing(),
    val look: Look = Look(),
    val effect: EffectUse? = null,
    val opacity: Float = 1f,
    /** How this clip arrives from the one before it. */
    val transition: Transition? = null,
    val animIn: Animation = Animation(),
    val animOut: Animation = Animation(),
    val loop: Loop = Loop(),
    val reversedFrom: ReverseOrigin? = null,
) {
    val durationUs: Long get() = ((outUs - inUs) / speed.toDouble()).roundToLong()
    val audible get() = media.isVideo && media.hasAudio && !muted && volume > 0f
}

/** Text, a sticker or a picture shown over the video. */
data class Overlay(
    /** Positioned in a reference frame [VideoProject.REFERENCE] units wide. */
    val layer: Layer,
    val startUs: Long,
    val endUs: Long,
    val animIn: Animation = Animation(),
    val animOut: Animation = Animation(),
    val loop: Loop = Loop(),
) {
    val id get() = layer.id
}

data class AudioClip(
    val id: Int,
    val uri: String,
    val name: String,
    /** Length of the whole source file. */
    val sourceUs: Long,
    val startUs: Long,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
) {
    val durationUs: Long get() = ((outUs - inUs) / speed.toDouble()).roundToLong()
    val endUs get() = startUs + durationUs
}

/** A clip with its position on the timeline. */
data class Placed(val index: Int, val clip: Clip, val startUs: Long, val overlapUs: Long) {
    val endUs get() = startUs + clip.durationUs

    /** The source time shown at timeline time [timeUs]. */
    fun sourceUs(timeUs: Long): Long {
        val local = (timeUs - startUs).coerceIn(0, clip.durationUs)
        return (clip.inUs + (local * clip.speed.toDouble()).roundToLong()).coerceIn(clip.inUs, max(clip.inUs, clip.outUs - 1))
    }
}

/** What is on screen at one instant: one clip, or two while a transition runs. */
data class FrameState(
    val from: Placed?,
    val clip: Placed,
    /** 0..1 through the transition from [from] to [clip]. */
    val progress: Float,
)

enum class Aspect(val label: String, val width: Int, val height: Int) {
    ORIGINAL("Original", 0, 0), WIDE("16:9", 16, 9), STORY("9:16", 9, 16), SQUARE("1:1", 1, 1),
    PORTRAIT("4:5", 4, 5), CLASSIC("4:3", 4, 3), TALL("3:4", 3, 4), CINEMA("21:9", 21, 9),
}

data class VideoProject(
    val aspectWidth: Int = 16,
    val aspectHeight: Int = 9,
    val background: Int = -16777216,
    val clips: List<Clip> = emptyList(),
    val overlays: List<Overlay> = emptyList(),
    val audio: List<AudioClip> = emptyList(),
    val nextId: Int = 1,
    /** Beat marks on the timeline, in microseconds, sorted. */
    val beats: List<Long> = emptyList(),
) {
    val ratio get() = aspectWidth.toFloat() / aspectHeight
    val referenceHeight get() = REFERENCE / ratio

    /** Clip positions. A transition makes neighbouring clips overlap. */
    val timeline: List<Placed> by lazy {
        var end = 0L
        var previous: Clip? = null
        clips.mapIndexed { i, clip ->
            val overlap = previous?.let { overlap(it, clip) } ?: 0L
            val start = end - overlap
            end = start + clip.durationUs
            previous = clip
            Placed(i, clip, start, overlap)
        }
    }

    private fun overlap(before: Clip, after: Clip): Long {
        val t = after.transition ?: return 0
        return min(t.durationUs, min(before.durationUs, after.durationUs) / 2).coerceAtLeast(0)
    }

    val durationUs: Long get() = timeline.lastOrNull()?.endUs ?: 0L

    fun placed(id: Int) = timeline.firstOrNull { it.clip.id == id }
    fun clip(id: Int?) = clips.firstOrNull { it.id == id }
    fun overlay(id: Int?) = overlays.firstOrNull { it.id == id }
    fun sound(id: Int?) = audio.firstOrNull { it.id == id }

    fun at(timeUs: Long): FrameState? {
        val list = timeline
        if (list.isEmpty()) return null
        val t = timeUs.coerceIn(0, max(0, durationUs - 1))
        val index = list.indexOfLast { it.startUs <= t }.coerceAtLeast(0)
        val current = list[index]
        if (current.overlapUs > 0 && t < current.startUs + current.overlapUs && index > 0) {
            val progress = (t - current.startUs).toFloat() / current.overlapUs
            return FrameState(list[index - 1], current, progress)
        }
        return FrameState(null, current, 1f)
    }

    fun overlaysAt(timeUs: Long) = overlays.filter { it.layer.visible && timeUs >= it.startUs && timeUs < it.endUs }

    // ------------------------------------------------------------ clips

    fun newClip(media: MediaRef, id: Int = nextId) = Clip(
        id, media, 0, if (media.isVideo) max(MIN_CLIP_US, media.durationUs) else IMAGE_US,
    )

    /** Adds clips before position [at]; the end by default. The first clip may set the shape. */
    fun addClips(media: List<MediaRef>, at: Int = clips.size): VideoProject {
        var id = nextId
        val added = media.map { newClip(it, id++) }
        val list = clips.toMutableList().also { it.addAll(at.coerceIn(0, clips.size), added) }
        val first = media.firstOrNull()
        return if (clips.isEmpty() && first != null && first.width > 0 && first.height > 0) {
            val divisor = gcd(first.width, first.height)
            copy(clips = list, nextId = id, aspectWidth = first.width / divisor, aspectHeight = first.height / divisor)
        } else copy(clips = list, nextId = id)
    }

    fun update(clip: Clip) = copy(clips = clips.map { if (it.id == clip.id) clip else it })

    /** Cuts a clip in two at a timeline time. Returns this project if a part would be too short. */
    fun split(id: Int, timeUs: Long): VideoProject {
        val p = placed(id) ?: return this
        val clip = p.clip
        val local = timeUs - p.startUs
        if (local < MIN_CLIP_US || clip.durationUs - local < MIN_CLIP_US) return this
        val cut = p.sourceUs(timeUs)
        val first = clip.copy(outUs = cut, animOut = Animation())
        val second = clip.copy(id = nextId, inUs = cut, transition = null, animIn = Animation())
        val list = clips.toMutableList()
        list[p.index] = first
        list.add(p.index + 1, second)
        // A reversed clip's halves keep no way back, as the origin covers the whole clip.
        if (clip.reversedFrom != null) {
            list[p.index] = first.copy(reversedFrom = null)
            list[p.index + 1] = second.copy(reversedFrom = null)
        }
        return copy(clips = list, nextId = nextId + 1)
    }

    fun duplicate(id: Int): VideoProject {
        val index = clips.indexOfFirst { it.id == id }
        if (index < 0) return this
        val list = clips.toMutableList().also { it.add(index + 1, clips[index].copy(id = nextId, transition = null)) }
        return copy(clips = list, nextId = nextId + 1)
    }

    fun remove(id: Int): VideoProject {
        val list = clips.filterNot { it.id == id }
        return copy(clips = list.mapIndexed { i, c -> if (i == 0) c.copy(transition = null) else c })
    }

    fun move(id: Int, to: Int): VideoProject {
        val from = clips.indexOfFirst { it.id == id }
        if (from < 0) return this
        val target = to.coerceIn(0, clips.size - 1)
        if (target == from) return this
        val list = clips.toMutableList().also { it.add(target, it.removeAt(from)) }
        // The first clip has nothing to arrive from.
        return copy(clips = list.mapIndexed { i, c -> if (i == 0) c.copy(transition = null) else c })
    }

    /** Sets a clip's source range, keeping it valid. */
    fun trim(id: Int, inUs: Long, outUs: Long): VideoProject {
        val clip = clip(id) ?: return this
        val limit = if (clip.media.isVideo) max(MIN_CLIP_US, clip.media.durationUs) else MAX_IMAGE_US
        val least = min((MIN_CLIP_US * clip.speed).toLong(), limit)
        val from = inUs.coerceIn(0, limit - least)
        val to = outUs.coerceIn(from + least, limit)
        return update(clip.copy(inUs = from, outUs = to))
    }

    fun setSpeed(id: Int, speed: Float): VideoProject {
        val clip = clip(id) ?: return this
        return update(clip.copy(speed = speed.coerceIn(MIN_SPEED, MAX_SPEED)))
    }

    /** Swaps a clip's file while keeping its look, framing and, where possible, its length. */
    fun replace(id: Int, media: MediaRef): VideoProject {
        val clip = clip(id) ?: return this
        val wanted = clip.outUs - clip.inUs
        val out = if (media.isVideo) min(wanted, max(MIN_CLIP_US, media.durationUs)) else min(wanted, MAX_IMAGE_US)
        return update(clip.copy(media = media, inUs = 0, outUs = out, reversedFrom = null))
    }

    fun setTransition(id: Int, transition: Transition?, everywhere: Boolean = false) = copy(
        clips = clips.mapIndexed { i, c ->
            if (i > 0 && (everywhere || c.id == id)) c.copy(transition = transition) else c
        }
    )

    /** Moves a clip's sound onto its own audio track and silences the clip. */
    fun extractAudio(id: Int): VideoProject {
        val p = placed(id) ?: return this
        val clip = p.clip
        if (!clip.media.isVideo || !clip.media.hasAudio) return this
        val sound = AudioClip(
            nextId, clip.media.uri, clip.media.name, clip.media.durationUs, p.startUs, clip.inUs, clip.outUs,
            clip.speed, clip.keepPitch, clip.volume,
        )
        return update(clip.copy(muted = true)).copy(audio = audio + sound, nextId = nextId + 1)
    }

    // ------------------------------------------------------------ overlays and sound

    /** Adds the layer built by [make] for [lengthUs] from [atUs]. Its id is `nextId - 1` afterwards. */
    fun addOverlay(atUs: Long, lengthUs: Long = OVERLAY_US, make: (id: Int) -> Layer): VideoProject {
        val start = atUs.coerceIn(0, max(0, durationUs - MIN_CLIP_US))
        val end = min(start + lengthUs, max(durationUs, start + MIN_CLIP_US))
        return copy(overlays = overlays + Overlay(make(nextId), start, end), nextId = nextId + 1)
    }

    fun update(overlay: Overlay) = copy(overlays = overlays.map { if (it.id == overlay.id) overlay else it })

    fun duplicateOverlay(id: Int): VideoProject {
        val o = overlay(id) ?: return this
        val t = o.layer.transform
        val layer = o.layer.update(id = nextId, transform = t.copy(x = t.x + 40, y = t.y + 40))
        return copy(overlays = overlays + o.copy(layer = layer), nextId = nextId + 1)
    }

    fun removeOverlay(id: Int) = copy(overlays = overlays.filterNot { it.id == id })

    fun addAudio(uri: String, name: String, sourceUs: Long, atUs: Long): VideoProject {
        val start = atUs.coerceAtLeast(0)
        val room = max(MIN_CLIP_US, durationUs - start)
        val out = if (durationUs > 0) min(sourceUs, room) else sourceUs
        return copy(audio = audio + AudioClip(nextId, uri, name, sourceUs, start, 0, out), nextId = nextId + 1)
    }

    fun update(sound: AudioClip) = copy(audio = audio.map { if (it.id == sound.id) sound else it })

    fun splitAudio(id: Int, timeUs: Long): VideoProject {
        val s = sound(id) ?: return this
        val local = timeUs - s.startUs
        if (local < MIN_CLIP_US || s.durationUs - local < MIN_CLIP_US) return this
        val cut = s.inUs + (local * s.speed.toDouble()).roundToLong()
        val first = s.copy(outUs = cut, fadeOutUs = 0)
        val second = s.copy(id = nextId, inUs = cut, startUs = timeUs, fadeInUs = 0)
        return copy(audio = audio.flatMap { if (it.id == id) listOf(first, second) else listOf(it) }, nextId = nextId + 1)
    }

    fun removeAudio(id: Int) = copy(audio = audio.filterNot { it.id == id })

    fun duplicateAudio(id: Int): VideoProject {
        val s = sound(id) ?: return this
        return copy(audio = audio + s.copy(id = nextId, startUs = s.endUs), nextId = nextId + 1)
    }

    /** Slides an overlay along the timeline, keeping its length. */
    fun moveOverlay(id: Int, startUs: Long): VideoProject {
        val o = overlay(id) ?: return this
        val length = o.endUs - o.startUs
        val start = startUs.coerceIn(0, max(0, durationUs - length))
        return update(o.copy(startUs = start, endUs = start + length))
    }

    /** Changes when an overlay appears and disappears. */
    fun timeOverlay(id: Int, startUs: Long, endUs: Long): VideoProject {
        val o = overlay(id) ?: return this
        val last = max(durationUs, o.endUs)
        val start = startUs.coerceIn(0, max(0, min(last, endUs) - MIN_CLIP_US))
        return update(o.copy(startUs = start, endUs = endUs.coerceIn(start + MIN_CLIP_US, max(last, start + MIN_CLIP_US))))
    }

    fun moveAudio(id: Int, startUs: Long): VideoProject {
        val s = sound(id) ?: return this
        return update(s.copy(startUs = startUs.coerceIn(0, max(0, durationUs - MIN_CLIP_US))))
    }

    /** Drags the left edge of a sound: it starts later (or earlier) and the end stays put. */
    fun trimAudioStart(id: Int, startUs: Long): VideoProject {
        val s = sound(id) ?: return this
        val earliest = max(0, s.startUs - (s.inUs / s.speed.toDouble()).toLong())
        val start = startUs.coerceIn(earliest, max(earliest, s.endUs - MIN_CLIP_US))
        val inUs = (s.inUs + ((start - s.startUs) * s.speed.toDouble()).roundToLong()).coerceIn(0, s.outUs - 1)
        return update(s.copy(startUs = start, inUs = inUs))
    }

    /** Drags the right edge of a sound. */
    fun trimAudioEnd(id: Int, endUs: Long): VideoProject {
        val s = sound(id) ?: return this
        val out = s.inUs + ((endUs - s.startUs) * s.speed.toDouble()).roundToLong()
        val least = min(s.sourceUs, s.inUs + (MIN_CLIP_US * s.speed.toDouble()).roundToLong())
        return update(s.copy(outUs = out.coerceIn(least, max(least, s.sourceUs))))
    }

    /** Mutes every clip and removes added sound, leaving [uri] as the only sound. */
    fun replaceSound(uri: String, name: String, sourceUs: Long): VideoProject =
        copy(clips = clips.map { it.copy(muted = true) }, audio = emptyList()).addAudio(uri, name, sourceUs, 0)

    /** Output pixel size whose shorter side is [shortSide], rounded to even numbers. */
    fun size(shortSide: Int): Pair<Int, Int> {
        fun even(v: Float) = max(2, (v / 2).roundToInt() * 2)
        return if (ratio >= 1f) even(shortSide * ratio) to even(shortSide.toFloat())
        else even(shortSide.toFloat()) to even(shortSide / ratio)
    }

    /** Changes the frame shape, keeping overlays at the same relative height. */
    fun reshape(width: Int, height: Int): VideoProject {
        val old = referenceHeight
        val next = copy(aspectWidth = width, aspectHeight = height)
        val k = next.referenceHeight / old
        return next.copy(overlays = overlays.map {
            val t = it.layer.transform
            it.copy(layer = it.layer.update(transform = t.copy(y = t.y * k)))
        })
    }

    companion object {
        const val REFERENCE = 1000f
        const val MIN_CLIP_US = 100_000L
        const val IMAGE_US = 3_000_000L
        const val MAX_IMAGE_US = 600_000_000L
        const val OVERLAY_US = 3_000_000L
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 8f

        private fun gcd(a: Int, b: Int): Int = if (b == 0) max(1, a) else gcd(b, a % b)
    }
}
