package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSessionTest {
    @Test
    fun manyStepsInsideAToolAreOneStepInTheHistory() {
        var history = Undo("start")
        var tool = ToolSession.begin(history.present)
        tool = tool.record("preset").record("preset, slider 30").record("preset, slider 70")
        assertEquals("start", history.present)
        history = history.push(tool.working!!)
        assertEquals("preset, slider 70", history.present)
        assertEquals(listOf("start"), history.past)
        assertEquals("start", history.undo().present)
        assertEquals("preset, slider 70", history.undo().redo().present)
    }

    @Test
    fun cancellingLeavesTheHistoryAlone() {
        val history = Undo("start")
        val tool = ToolSession.begin(history.present).record("changed")
        assertEquals("changed", tool.working)
        assertEquals("start", history.present)
        assertFalse(history.canUndo)
    }

    @Test
    fun undoInsideAToolWalksItsOwnSteps() {
        var tool = ToolSession.begin("a").record("b").record("c")
        tool = tool.undo()
        assertEquals("b", tool.present)
        assertTrue(tool.canRedo)
        tool = tool.undo()
        assertEquals("a", tool.present)
        assertNull(tool.working)
        assertFalse(tool.canUndo)
        tool = tool.redo().redo()
        assertEquals("c", tool.working)
    }

    @Test
    fun aNewStepAfterUndoDropsTheUndoneOnes() {
        val tool = ToolSession.begin("a").record("b").record("c").undo().record("d")
        assertEquals(listOf("a", "b", "d"), tool.trail)
        assertFalse(tool.canRedo)
    }

    @Test
    fun recordingTheSameStateTwiceAddsNothing() {
        val tool = ToolSession.begin("a").record("a")
        assertNull(tool.working)
        assertEquals(1, tool.trail.size)
    }

    @Test
    fun aSessionThatEndsBackAtTheStartRecordsNothing() {
        val tool = ToolSession.begin("a").record("b").undo()
        assertNull(tool.working)
    }
}
