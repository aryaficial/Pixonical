package com.mediastudio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

private const val S = 1_000_000L

class AudioProjectTest {
    private val a = AudioSource("file:///a", "a", 10 * S)
    private val b = AudioSource("file:///b", "b", 6 * S)
    private val two = AudioProject().add(listOf(a, b))

    @Test
    fun piecesFollowEachOtherWithTheirGaps() {
        assertEquals(16 * S, two.durationUs)
        val spaced = two.spaced(2 * S)
        assertEquals(listOf(0L, 12 * S), spaced.timeline.map { it.startUs })
        assertEquals(null, spaced.at(11 * S))
    }

    @Test
    fun cuttingARangeAcrossTwoPiecesClosesTheHole() {
        val cut = two.cut(8 * S, 12 * S)
        assertEquals(12 * S, cut.durationUs)
        assertEquals(listOf(0L to 8 * S, 2 * S to 6 * S), cut.pieces.map { it.inUs to it.outUs })
        assertEquals(cut.pieces.size, cut.pieces.map { it.id }.toSet().size)
    }

    @Test
    fun keepingARangeDropsTheRest() {
        val kept = two.keep(2 * S, 5 * S)
        assertEquals(3 * S, kept.durationUs)
        assertEquals(2 * S, kept.pieces.single().inUs)
    }

    @Test
    fun splittingRespectsSpeedAndRefusesSlivers() {
        val fast = two.update(two.pieces[0].copy(speed = 2f, fadeInUs = S, fadeOutUs = S))
        val split = fast.split(2 * S)
        assertEquals(4 * S, split.pieces[0].outUs)
        assertEquals(4 * S, split.pieces[1].inUs)
        assertEquals(0L, split.pieces[0].fadeOutUs)
        assertEquals(S, split.pieces[1].fadeOutUs)
        assertEquals(fast.durationUs, split.durationUs)
        assertSame(two, two.split(10 * S + 1000))
    }

    @Test
    fun mixNeedsFollowTheTimelineAndSwappingKeepsEdits() {
        val edited = two.trim(two.pieces[1].id, S, 100 * S).fadeEnds(S, 2 * S)
        val needs = edited.needs()
        assertEquals(10 * S, needs[1].startUs)
        assertEquals(6 * S, needs[1].outUs)
        assertEquals(S, needs[0].fadeInUs)
        assertEquals(2 * S, needs[1].fadeOutUs)
        val clean = edited.swap(b.uri, b.copy(uri = "file:///clean"))
        assertEquals("file:///clean", clean.pieces[1].source.uri)
        assertEquals(S, clean.pieces[1].inUs)
        assertEquals(listOf("b", "a"), two.move(two.pieces[1].id, 0).pieces.map { it.source.name })
    }

    @Test
    fun effectsAreMixedAtTheirTimeAndCutOffAtTheEnd() {
        val with = two.addEffect("pop", "Pop", "file:///pop.wav", S, 15 * S + S / 2)
        assertEquals(3, with.needs().size)
        val effect = with.needs().last()
        assertEquals("file:///pop.wav", effect.uri)
        // Moved back so that it fits before the end, or at least starts inside the track.
        assertEquals(true, effect.startUs < 16 * S)
        assertEquals(true, effect.startUs + effect.durationUs <= 16 * S)
    }

    @Test
    fun editingTheTrackKeepsAndMovesEffects() {
        val with = two.addEffect("pop", "Pop", "file:///pop.wav", S / 2, 13 * S).addEffect("boing", "Boing", "file:///b.wav", S / 2, 2 * S)
        assertEquals(2, with.split(5 * S).effects.size)
        assertEquals(2, with.duplicate(with.pieces[0].id).effects.size)
        val cut = with.cut(8 * S, 12 * S)
        assertEquals(listOf(9 * S, 2 * S), cut.effects.map { it.startUs })
        val kept = with.keep(12 * S, 16 * S)
        assertEquals(listOf(S), kept.effects.map { it.startUs })
        assertEquals(1, with.removeEffect(with.effects[0].id).effects.size)
    }
}
