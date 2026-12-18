package com.mediastudio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TimelineEditTest {
    private val a = AudioSource("a", "a", 10_000_000)
    private val b = AudioSource("b", "b", 4_000_000)
    private fun project() = AudioProject().add(listOf(a, b))

    @Test fun trimStartShortensAndClamps() {
        val p = project().trimStartBy(1, 1_000_000)
        assertEquals(1_000_000, p.piece(1)!!.inUs)
        assertEquals(9_000_000, p.piece(1)!!.durationUs)
        assertEquals(1_000_000, p.piece(1)!!.gapUs)
        assertEquals(project().timeline[0].endUs, p.timeline[0].endUs)
        val ripple = project().trimStartBy(1, 1_000_000, keepEnd = false)
        assertEquals(0, ripple.piece(1)!!.gapUs)
        assertEquals(9_000_000, ripple.timeline[0].endUs)
        val tooFar = project().trimStartBy(1, 99_000_000)
        assertEquals(AudioProject.MIN_US, tooFar.piece(1)!!.durationUs)
        assertEquals(0, project().trimStartBy(1, -5_000_000).piece(1)!!.inUs)
        // Pulling the start earlier is limited by the silence in front of it.
        val gapped = project().let { it.update(it.piece(2)!!.copy(inUs = 2_000_000, gapUs = 500_000)) }
        val pulled = gapped.trimStartBy(2, -1_000_000)
        assertEquals(1_500_000, pulled.piece(2)!!.inUs)
        assertEquals(0, pulled.piece(2)!!.gapUs)
    }

    @Test fun trimEndStaysInsideFile() {
        val p = project().trimEndBy(1, -2_000_000)
        assertEquals(8_000_000, p.piece(1)!!.durationUs)
        assertEquals(10_000_000, p.trimEndBy(1, 50_000_000).piece(1)!!.outUs)
    }

    @Test fun trimUsesSpeed() {
        val fast = project().update(project().piece(1)!!.copy(speed = 2f))
        assertEquals(5_000_000, fast.piece(1)!!.durationUs)
        val t = fast.trimEndBy(1, -1_000_000)
        assertEquals(4_000_000, t.piece(1)!!.durationUs)
    }

    @Test fun fadesFollowShorterPiece() {
        val p = project().let { it.update(it.piece(2)!!.copy(fadeInUs = 3_000_000, fadeOutUs = 3_000_000)) }
        val t = p.trimEndBy(2, -2_500_000)
        assertEquals(1_500_000, t.piece(2)!!.fadeInUs)
        assertEquals(1_500_000, t.piece(2)!!.fadeOutUs)
    }

    @Test fun dropIndexByMiddles() {
        val p = project()  // a 0..10s, b 10..14s
        assertEquals(0, p.dropIndex(2, 2_000_000))
        assertEquals(1, p.dropIndex(2, 12_000_000))
        assertEquals(1, p.dropIndex(1, 13_000_000))
        assertEquals(0, p.dropIndex(1, 3_000_000))
    }

    @Test fun nearestPicksGapNeighbour() {
        val p = project().let { it.update(it.piece(2)!!.copy(gapUs = 2_000_000)) } // b starts at 12s
        assertEquals(2, p.nearest(11_500_000)!!.piece.id)
        assertEquals(1, p.nearest(10_300_000)!!.piece.id)
        assertSame(null, AudioProject().nearest(5))
    }
}
