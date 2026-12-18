package com.mediastudio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultitrackTest {
    private val music = AudioSource("m", "music", 20_000_000)
    private val voice = AudioSource("v", "voice", 5_000_000)

    @Test fun tracksPlayAtTheSameTime() {
        val p = AudioProject().add(listOf(music)).addAt(listOf(voice), 3_000_000)
        assertEquals(2, p.trackCount)
        assertEquals(listOf(0, 1), p.pieces.map { it.track })
        assertEquals(listOf(0L, 3_000_000L), p.timeline.map { it.startUs })
        assertEquals(20_000_000L, p.durationUs)
        assertEquals(2, p.needs().size)
    }

    @Test fun addAtUsesFreeSpaceOnFirstTrack() {
        val p = AudioProject().add(listOf(voice)).addAt(listOf(voice), 5_000_000)
        assertEquals(1, p.trackCount)
        assertEquals(10_000_000L, p.durationUs)
        assertEquals(5_000_000L, p.timeline[1].startUs)
    }

    @Test fun moveToAnotherTrackKeepsOthersPlace() {
        val p = AudioProject().add(listOf(voice, voice, voice)) // 0,5,10
        val q = p.moveTo(2, 1, 7_000_000)
        assertEquals(1, q.piece(2)!!.track)
        assertEquals(7_000_000L, q.placed(2)!!.startUs)
        assertEquals(0L, q.placed(1)!!.startUs)
        assertEquals(10_000_000L, q.placed(3)!!.startUs)
    }

    @Test fun movingOverNeighbourSnapsToFreeSpot() {
        val p = AudioProject().add(listOf(voice, voice)) // 0..5, 5..10
        val at = p.placement(1, 0, 6_000_000)
        assertEquals(10_000_000L, at) // after piece 2, nearest free
        val q = p.moveTo(1, 0, 6_000_000)
        assertEquals(listOf(2, 1), q.timeline.map { it.piece.id })
        assertEquals(5_000_000L, q.placed(2)!!.startUs)
        assertEquals(10_000_000L, q.placed(1)!!.startUs)
    }

    @Test fun removeLeavesFollowersWhereTheyWere() {
        val p = AudioProject().add(listOf(voice, voice, voice))
        val q = p.remove(2)
        assertEquals(10_000_000L, q.placed(3)!!.startUs)
    }

    @Test fun trimEndLeavesFollowerInPlace() {
        val p = AudioProject().add(listOf(voice, voice))
        val q = p.trimEndBy(1, -2_000_000)
        assertEquals(5_000_000L, q.placed(2)!!.startUs)
        assertEquals(3_000_000L, q.piece(1)!!.durationUs)
    }

    @Test fun splitPieceOnlyCutsChosenLayer() {
        val p = AudioProject().add(listOf(music)).addAt(listOf(voice), 2_000_000)
        val q = p.splitPiece(2, 4_000_000)
        assertEquals(3, q.pieces.size)
        assertEquals(1, q.pieces.count { it.track == 0 })
        val all = p.splitAll(4_000_000)
        assertEquals(4, all.pieces.size)
    }

    @Test fun cutRemovesFromEveryTrack() {
        val p = AudioProject().add(listOf(music)).addAt(listOf(voice), 2_000_000) // voice 2..7
        val q = p.cut(8_000_000, 12_000_000)
        assertEquals(16_000_000L, q.durationUs)
        assertEquals(2_000_000L, q.pieces.first { it.track == 1 }.let { q.placed(it.id)!!.startUs })
    }

    @Test fun keepShiftsToZero() {
        val p = AudioProject().add(listOf(music)).addAt(listOf(voice), 2_000_000)
        val q = p.keep(1_000_000, 6_000_000)
        assertEquals(5_000_000L, q.durationUs)
        assertTrue(q.timeline.all { it.startUs >= 0 })
        assertEquals(1_000_000L, q.timeline.first { it.piece.track == 1 }.startUs)
    }
}

class LayerTest {
    private val a = AudioSource("a", "a", 4_000_000)
    private val b = AudioSource("b", "b", 2_000_000)

    @Test fun mutedLayerIsNotPlayed() {
        val p = AudioProject().add(listOf(a)).addAt(listOf(b), 0)
        assertEquals(2, p.needs().size)
        val q = p.toggleMute(1)
        assertTrue(q.isMuted(1))
        assertEquals(1, q.needs().size)
        assertEquals(2, q.toggleMute(1).needs().size)
        assertEquals(4_000_000L, q.durationUs)
    }

    @Test fun explicitNewLayerStartsAnotherTrack() {
        val p = AudioProject().add(listOf(a)).addAt(listOf(b), 5_000_000, newLayer = true)
        assertEquals(2, p.trackCount) // would have fitted on layer 0 after the end, but a new layer was asked for
        assertEquals(1, p.pieces.last().track)
        val q = AudioProject().addAt(listOf(a), 0, newLayer = true)
        assertEquals(1, q.trackCount) // nothing to be on top of yet
    }
}
