package com.mediastudio.video.timeline

import com.mediastudio.image.draw.TextAlignment
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.Transform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val S = 1_000_000L

class TimelineTest {
    private fun video(name: String, seconds: Long, audio: Boolean = true) =
        MediaRef("file:///$name", name, true, 1920, 1080, seconds * S, 0, audio)

    private val two = VideoProject().addClips(listOf(video("a", 10), video("b", 6)))

    @Test
    fun firstClipSetsShapeAndClipsFollowEachOther() {
        assertEquals(16 to 9, two.aspectWidth to two.aspectHeight)
        assertEquals(16 * S, two.durationUs)
        assertEquals(listOf(0L, 10 * S), two.timeline.map { it.startUs })
        assertEquals(1920 to 1080, two.size(1080))
        assertEquals(608 to 1080, two.reshape(9, 16).size(608).let { it.first to 1080 })
        val (w, h) = two.reshape(9, 16).size(720)
        assertEquals(720 to 1280, w to h)
    }

    @Test
    fun transitionsOverlapAndAreLimitedByClipLength() {
        val p = two.setTransition(2, Transition(TransitionType.DISSOLVE, 2 * S))
        assertEquals(14 * S, p.durationUs)
        val state = p.at(9 * S)!!
        assertEquals(1, state.from!!.clip.id)
        assertEquals(2, state.clip.clip.id)
        assertEquals(0.5f, state.progress, 0.001f)
        assertNull(p.at(5 * S)!!.from)
        val short = two.trim(2, 0, S).setTransition(2, Transition(TransitionType.ZOOM, 5 * S))
        assertEquals(S / 2, short.placed(2)!!.overlapUs)
        // The first clip never has a transition.
        assertNull(two.setTransition(1, Transition(TransitionType.ZOOM), everywhere = true).clips[0].transition)
        assertNull(p.move(2, 0).clips[0].transition)
        assertNull(p.remove(1).clips[0].transition)
    }

    @Test
    fun splitKeepsTotalLengthAndSourceContinuity() {
        val fast = two.setSpeed(1, 2f)
        val split = fast.split(1, 2 * S)
        assertEquals(3, split.clips.size)
        assertEquals(fast.durationUs, split.durationUs)
        assertEquals(4 * S, split.clips[0].outUs)
        assertEquals(4 * S, split.clips[1].inUs)
        assertEquals(listOf(1, 3, 2), split.clips.map { it.id })
        assertSame(fast, fast.split(1, 1000))
        assertSame(fast, fast.split(1, fast.placed(1)!!.endUs - 1000))
    }

    @Test
    fun trimClampsToTheSource() {
        val p = two.trim(1, -5, 99 * S)
        assertEquals(0, p.clips[0].inUs)
        assertEquals(10 * S, p.clips[0].outUs)
        val tiny = two.trim(1, 10 * S, 10 * S)
        assertEquals(VideoProject.MIN_CLIP_US, tiny.clips[0].durationUs)
        val still = VideoProject().addClips(listOf(MediaRef("u", "i", false, 100, 100)))
        assertEquals(3 * S, still.durationUs)
        assertEquals(20 * S, still.trim(1, 0, 20 * S).durationUs)
    }

    @Test
    fun sourceTimeFollowsSpeed() {
        val p = two.trim(1, 2 * S, 8 * S).setSpeed(1, 0.5f)
        assertEquals(12 * S, p.clips[0].durationUs)
        assertEquals(3 * S, p.placed(1)!!.sourceUs(2 * S))
        assertEquals(8 * S - 1, p.placed(1)!!.sourceUs(50 * S))
    }

    @Test
    fun extractingSoundMutesTheClipAndKeepsItInPlace() {
        val p = two.extractAudio(2)
        assertTrue(p.clips[1].muted)
        assertEquals(10 * S, p.audio.single().startUs)
        assertEquals(6 * S, p.audio.single().durationUs)
        val sounds = p.sounds()
        assertEquals(2, sounds.size)
        assertEquals(listOf(0L, 10 * S), sounds.map { it.startUs })
        // Added sound never runs past the picture.
        val long = two.addAudio("m", "music", 100 * S, 12 * S)
        assertEquals(4 * S, long.sounds().last().durationUs)
        val replaced = two.replaceSound("m", "music", 100 * S)
        assertEquals(1, replaced.sounds().size)
        assertEquals(16 * S, replaced.sounds()[0].durationUs)
    }

    @Test
    fun soundCrossFadesWithTransitions() {
        val sounds = two.setTransition(2, Transition(TransitionType.DISSOLVE, S)).sounds()
        assertEquals(S, sounds[0].fadeOutUs)
        assertEquals(S, sounds[1].fadeInUs)
        assertEquals(9 * S, sounds[1].startUs)
    }

    @Test
    fun audioSplitAndOverlays() {
        val p = two.addAudio("m", "music", 100 * S, 0).splitAudio(3, 4 * S)
        assertEquals(listOf(4 * S, 12 * S), p.audio.map { it.durationUs })
        assertEquals(4 * S, p.audio[1].inUs)
        val o = p.addOverlay(99 * S) { StickerLayer(it, "x", Transform(500f, 281f)) }
        val overlay = o.overlays.single()
        assertTrue(overlay.startUs < o.durationUs && overlay.endUs <= o.durationUs)
        assertEquals(1, o.overlaysAt(overlay.startUs).size)
        assertEquals(0, o.overlaysAt(overlay.endUs).size)
        val tall = o.reshape(9, 16)
        assertEquals(0.5f, tall.overlays[0].layer.transform.y / tall.referenceHeight, 0.01f)
    }

    @Test
    fun animationsStartAwayAndEndInPlace() {
        for (kind in AnimKind.entries) {
            assertEquals(AnimState(), Motion.state(kind, 1f))
            val start = Motion.state(kind, 0f)
            if (kind != AnimKind.NONE) assertTrue("$kind", start != AnimState())
        }
        val both = Motion.at(Animation(AnimKind.FADE, S), Animation(AnimKind.FADE, S), S / 4, 10 * S)
        assertEquals(0.25f, both.alpha, 0.001f)
        assertEquals(1f, Motion.at(Animation(AnimKind.FADE, S), Animation(AnimKind.FADE, S), 5 * S, 10 * S).alpha, 0f)
        assertEquals(0.5f, Motion.at(Animation(), Animation(AnimKind.FADE, S), 10 * S - S / 2, 10 * S).alpha, 0.001f)
        // A long animation is limited to half of the item.
        assertEquals(1f, Motion.at(Animation(AnimKind.FADE, 9 * S), Animation(), S, 2 * S).alpha, 0f)
    }

    @Test
    fun framingFitsOrFills() {
        val fit = Geometry.place(1000, 1000, Framing(), AnimState(), 200f, 100f)
        assertEquals(50f, fit.position[0], 0.01f)
        assertEquals(0f, fit.position[1], 0.01f)
        assertEquals(150f, fit.position[6], 0.01f)
        val fill = Geometry.place(1000, 1000, Framing(fit = Fit.FILL), AnimState(), 200f, 100f)
        assertEquals(0f, fill.position[0], 0.01f)
        assertEquals(-50f, fill.position[1], 0.01f)
        // A quarter turn fits by the turned shape.
        val turned = Geometry.place(200, 100, Framing(rotation = 90f), AnimState(), 100f, 200f)
        assertEquals(100f, turned.position[0], 0.01f)
        assertEquals(0f, turned.position[1], 0.01f)
    }

    @Test
    fun storedFrameCoordinatesUndoTheRotation() {
        // Turned a quarter clockwise, the top of the upright picture is the stored left edge.
        val (x, y) = Geometry.toStored(0.5f, 0f, 90)
        assertEquals(0f, x, 0.001f)
        assertEquals(0.5f, y, 0.001f)
        assertEquals(0f to 1f, Geometry.toStored(0f, 0f, 0))
        assertEquals(1f to 0f, Geometry.toStored(0f, 0f, 180))
    }

    @Test
    fun shaderCodesMatchTheEnums() {
        // The shaders select effects and transitions by position.
        assertEquals(
            listOf("BLUR", "MOTION", "GLOW", "DREAM", "TILT", "GLITCH", "RGB", "VHS", "SCANLINES", "PIXELATE",
                "DITHER", "LEAK", "PRISM", "SPARKLE", "DUST", "HALFTONE", "POSTERIZE", "SKETCH", "NEON", "EMBOSS",
                "MIRROR", "KALEIDOSCOPE", "SWIRL", "BULGE", "WAVE"),
            Effect.entries.map { it.name },
        )
        assertEquals(
            listOf("DISSOLVE", "FADE_BLACK", "FADE_WHITE", "SLIDE_LEFT", "SLIDE_RIGHT", "SLIDE_UP", "SLIDE_DOWN",
                "WIPE_LEFT", "WIPE_RIGHT", "WIPE_UP", "WIPE_DOWN", "ZOOM", "CIRCLE", "SPIN", "PIXELATE", "GLITCH", "BLUR"),
            TransitionType.entries.map { it.name },
        )
        assertEquals(3, TextAlignment.entries.size)
    }

    @Test
    fun overlaysMoveAndRetimeInsideTheVideo() {
        val p = two.addOverlay(2 * S) { StickerLayer(it, "star", Transform(0f, 0f)) }
        val id = p.overlays.single().id
        val moved = p.moveOverlay(id, 100 * S).overlay(id)!!
        assertEquals(16 * S, moved.endUs)
        assertEquals(13 * S, moved.startUs)
        val timed = p.timeOverlay(id, 4 * S, 1 * S).overlay(id)!!
        assertTrue(timed.endUs - timed.startUs >= VideoProject.MIN_CLIP_US)
        assertEquals(9 * S, p.timeOverlay(id, 2 * S, 9 * S).overlay(id)!!.endUs)
    }

    @Test
    fun trimmingSoundKeepsTheOtherEdgeFixed() {
        val p = two.addAudio("file:///m", "m", 20 * S, 2 * S)
        val id = p.audio.single().id
        val a = p.trimAudioStart(id, 5 * S).sound(id)!!
        assertEquals(5 * S, a.startUs)
        assertEquals(3 * S, a.inUs)
        assertEquals(p.sound(id)!!.endUs, a.endUs)
        // The start cannot be dragged before the beginning of the file.
        assertEquals(2 * S, p.trimAudioStart(id, 0).sound(id)!!.startUs)
        assertEquals(6 * S, p.trimAudioEnd(id, 8 * S).sound(id)!!.durationUs)
        assertEquals(20 * S, p.trimAudioEnd(id, 90 * S).sound(id)!!.outUs)
        assertEquals(2, p.duplicateAudio(id).audio.size)
    }

    @Test
    fun timelineLayout() {
        val lanes = TimelineMath.lanes(listOf(0L to 5L, 2L to 4L, 5L to 9L, 3L to 6L))
        assertEquals(listOf(0, 1, 0, 2), lanes.toList())
        assertEquals(10L, TimelineMath.snap(12, listOf(0L, 10L, 20L), 3))
        assertEquals(15L, TimelineMath.snap(15, listOf(0L, 10L, 20L), 3))
        assertEquals(1 * S, TimelineMath.rulerStep(80f, 60f))
        val b = two.clips[1].id
        assertEquals(0, TimelineMath.dropIndex(two, b, 1 * S))
        assertEquals(1, TimelineMath.dropIndex(two, b, 9 * S))
    }
}
